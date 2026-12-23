# Preserve original class/member names, source filenames, and line numbers so crash
# stack traces stay 100% human-readable without needing mapping files.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# Consumer ProGuard/R8 rules bundled by dependencies cover:
# - Room (room-runtime): RoomDatabase subclasses & no-arg constructors
# - kotlinx.serialization (kotlinx-serialization-core): @Serializable metadata,
#   Companion/INSTANCE serializer() methods, and $$serializer descriptor fields
# - Play Services Wearable (play-services-wearable): internal protobuf fields
# - Wear Tiles / ProtoLayout & Watch Face Complications: protobuf fields,
#   Parcelizer classes, and ComplicationData$SerializedForm
# - AAPT2 (aapt_rules.txt): manifest-registered Application, Activity, Service,
#   and BroadcastReceiver components (including Tile & Complication services)
