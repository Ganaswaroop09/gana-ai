package com.ganaai.app

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ganaai.app.data.db.GanaDatabase
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cold-start proof. CI builds have no app/google-services.json, which is exactly the build that
 * used to crash on the first frame because FirebaseAuth.getInstance() throws when no FirebaseApp
 * exists. This test launches the real activity in that configuration.
 */
@RunWith(AndroidJUnit4::class)
class AppStartupTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @After
    fun closeDatabase() {
        // Leave the process clean for the migration tests, which replace the database file.
        GanaDatabase.closeInstance()
    }

    @Test
    fun mainActivityOpens() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse("MainActivity must stay open", activity.isFinishing)
                assertFalse("MainActivity must not be destroyed", activity.isDestroyed)
            }
        }
    }

    @Test
    fun applicationWiresStorageWithoutFirebase() {
        val app = context.applicationContext as GanaApplication
        // Both of these used to throw during the first composition.
        app.authManager.currentUser.value
        assertFalse("no Firebase config means no session", app.authManager.isSignedIn)
        app.database.chatDao()
        app.chatRepository.searchConversations("")
    }
}
