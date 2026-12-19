# FocusShield R8 / ProGuard rules (Room, DataStore, Kotlin Coroutines)
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Preferences DataStore protobuf / serialization safety
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# Keep Android framework services and receivers
-keep class com.androidblocker.serious.core.blocker.vpn.FocusVpnService
-keep class com.androidblocker.serious.core.blocker.accessibility.BlockerAccessibilityService
-keep class com.androidblocker.serious.core.blocker.admin.FocusDeviceAdminReceiver
