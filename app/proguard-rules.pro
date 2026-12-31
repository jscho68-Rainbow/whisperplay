# Keep Whisper JNI callback methods from being stripped in release builds
-keep class com.whisperplay.core.whisper.WhisperNative { *; }
-keep interface com.whisperplay.core.whisper.WhisperNativeCallback { *; }
-keep class * implements com.whisperplay.core.whisper.WhisperNativeCallback { *; }
