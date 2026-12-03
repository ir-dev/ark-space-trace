# Ark Space Trace release shrinking rules.
# kotlinx.serialization: keep generated serializers of @Serializable classes (the library ships its
# own consumer rules; these cover the companion lookups used by Json.decodeFromString<T>()).
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
