# Keep Room database & entities safely during R8 optimization
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }

# Keep overlay service / tile service entry points referenced by AndroidManifest
-keep class com.ganaai.app.overlay.** { *; }
-keep class com.ganaai.app.GanaApplication { *; }
-keep class com.ganaai.app.MainActivity { *; }
-keep class com.ganaai.app.updater.** { *; }
-keep class com.ganaai.app.voice.** { *; }
-keep class com.ganaai.app.actions.** { *; }
-keep class com.ganaai.app.screen.** { *; }
-keep class com.ganaai.app.communication.** { *; }
-keep class com.ganaai.app.integrations.** { *; }

# Spotify App Remote SDK (uses Gson; Jackson mappers and base annotations are optional)
-keep class com.spotify.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn com.spotify.base.annotations.NotNull


# SQLCipher native bridge, loaded by name and reached through reflection in places.
-keep class net.zetetic.database.** { *; }
-keep class net.sqlcipher.** { *; }
-dontwarn net.zetetic.database.**
