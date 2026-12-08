-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep kotlinx.serialization generated serializers and companions
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-keepclassmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}

# WorkManager instantiates Worker subclasses via reflection
-keep class com.guzhengsvt.livewatcher.eink.data.WatchWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
