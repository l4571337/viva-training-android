# kotlinx.serialization keeps DTO serializers through its compiler plugin.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

# Room generates all database implementations at compile time.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.**
