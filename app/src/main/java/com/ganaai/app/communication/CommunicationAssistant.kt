package com.ganaai.app.communication

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.ganaai.app.actions.ActionResult
import java.util.Locale

/**
 * On-device Android bridge for Pipo Communication Assistant:
 * - Reads contacts locally via Contacts Provider ONLY when READ_CONTACTS is granted.
 * - Never uploads contacts to any external server.
 * - Opens WhatsApp using official Click to Chat URLs (user taps Send manually).
 * - Places calls using ACTION_CALL when CALL_PHONE is granted, otherwise safely falls back to ACTION_DIAL.
 */
class CommunicationAssistant(private val context: Context) {

    fun hasReadContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED

    fun hasCallPhonePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE,
        ) == PackageManager.PERMISSION_GRANTED

    fun findInstalledWhatsAppPackage(): String? {
        val pm = context.packageManager
        for (pkg in listOf(WHATSAPP_PACKAGE, WHATSAPP_BUSINESS_PACKAGE)) {
            val installed = try {
                pm.getLaunchIntentForPackage(pkg) != null
            } catch (_: Exception) {
                false
            }
            if (installed) return pkg
        }
        return null
    }

    fun isWhatsAppInstalled(): Boolean = findInstalledWhatsAppPackage() != null

    /**
     * Searches on-device Contacts Provider by display name.
     * Never uploads contacts anywhere. Deduplicates identical name + normalized number pairs.
     */
    fun findContactsByName(rawQuery: String): List<ContactMatch> {
        if (!hasReadContactsPermission()) return emptyList()
        val query = rawQuery.trim()
        if (query.isBlank()) return emptyList()

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%$query%")

        val matches = mutableListOf<ContactMatch>()
        val seenKeys = mutableSetOf<String>()
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val rawNumber = if (numberIdx >= 0) cursor.getString(numberIdx)?.trim().orEmpty() else ""
                    if (name.isBlank() || !CommunicationHelpers.isValidPhoneNumber(rawNumber)) continue
                    val digits = CommunicationHelpers.digitsOnly(rawNumber)
                    val dedupeKey = "${name.lowercase(Locale.ROOT)}|$digits"
                    if (!seenKeys.add(dedupeKey)) continue
                    matches.add(
                        ContactMatch(
                            displayName = name,
                            phoneNumber = rawNumber,
                            normalizedDigits = digits,
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }

        // Prefer exact name matches first when present
        val lowerQuery = query.lowercase(Locale.ROOT)
        val exact = matches.filter { it.displayName.lowercase(Locale.ROOT) == lowerQuery }
        return if (exact.size == 1) exact else matches
    }

    /**
     * Opens the recipient's WhatsApp chat with the message prefilled via the official
     * Click to Chat URL so the user taps Send inside WhatsApp.
     * Play-Protect-safe: does not require BIND_ACCESSIBILITY_SERVICE.
     */
    fun openWhatsAppChat(
        contact: ContactMatch,
        message: String,
    ): ActionResult {
        if (!CommunicationHelpers.isValidPhoneNumber(contact.phoneNumber)) {
            return ActionResult(
                succeeded = false,
                replyText = "${contact.displayName} doesn't have a valid phone number.",
                shouldScheduleFollowUp = false,
            )
        }
        val waPackage = findInstalledWhatsAppPackage()
            ?: return ActionResult(
                succeeded = false,
                replyText = "WhatsApp isn't installed on this phone.",
                shouldScheduleFollowUp = false,
            )

        val url = CommunicationHelpers.buildWhatsAppClickToChatUrl(
            phoneNumber = contact.phoneNumber,
            message = message,
        )
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage(waPackage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            ActionResult(
                succeeded = true,
                replyText = "Opened WhatsApp chat for ${contact.displayName} with your message ready. Tap Send to deliver it.",
                shouldScheduleFollowUp = false,
            )
        } catch (_: Exception) {
            ActionResult(
                succeeded = false,
                replyText = "I couldn't open WhatsApp for ${contact.displayName}.",
                shouldScheduleFollowUp = false,
            )
        }
    }

    /**
     * Initiates a phone call only after the user confirmed:
     * - Uses ACTION_CALL when CALL_PHONE permission is granted.
     * - Safely falls back to ACTION_DIAL when CALL_PHONE is unavailable.
     */
    fun initiateCall(contact: ContactMatch): ActionResult {
        if (!CommunicationHelpers.isValidPhoneNumber(contact.phoneNumber)) {
            return ActionResult(
                succeeded = false,
                replyText = "${contact.displayName} doesn't have a valid phone number.",
                shouldScheduleFollowUp = false,
            )
        }
        val telNumber = CommunicationHelpers.toTelUriNumber(contact.phoneNumber)
        val telUri = Uri.parse("tel:$telNumber")

        return if (hasCallPhonePermission()) {
            val callIntent = Intent(Intent.ACTION_CALL, telUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(callIntent)
                ActionResult(
                    succeeded = true,
                    replyText = "Calling ${contact.displayName}.",
                    shouldScheduleFollowUp = false,
                )
            } catch (_: SecurityException) {
                openDialerFallback(telUri, contact.displayName)
            } catch (_: Exception) {
                ActionResult(
                    succeeded = false,
                    replyText = "I couldn't start the call to ${contact.displayName}.",
                    shouldScheduleFollowUp = false,
                )
            }
        } else {
            openDialerFallback(telUri, contact.displayName)
        }
    }

    private fun openDialerFallback(telUri: Uri, displayName: String): ActionResult {
        val dialIntent = Intent(Intent.ACTION_DIAL, telUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(dialIntent)
            ActionResult(
                succeeded = true,
                replyText = "Opened the dialer for $displayName. Grant Phone permission in Gana AI Permissions for direct calling.",
                shouldScheduleFollowUp = false,
            )
        } catch (_: Exception) {
            ActionResult(
                succeeded = false,
                replyText = "I couldn't open the phone dialer for $displayName.",
                shouldScheduleFollowUp = false,
            )
        }
    }

    companion object {
        const val WHATSAPP_PACKAGE = "com.whatsapp"
        const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"
    }
}
