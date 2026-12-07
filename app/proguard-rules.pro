# Dhvani R8 / ProGuard Rules

# Preserve JNI bridge and all native methods
-keep class in.satishyadav.dhvani.jni.LameEncoderJni {
    *;
}
-keepclasseswithmembernames class * {
    native <methods>;
}

# Preserve Room Database, Entities, and DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao interface *
-dontwarn androidx.room.paging.**

# Preserve DataStore Preferences protobuf/runtime internals
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# Media3 ExoPlayer keep rules are bundled via AAR consumer rules; guard optional reflection
-dontwarn androidx.media3.**
