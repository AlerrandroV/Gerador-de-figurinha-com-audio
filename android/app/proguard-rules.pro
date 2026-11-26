# JNI do Node.js
-keep class br.figurinhacomaudio.admin.node.NodeBridge { native <methods>; }
# FFmpegKit chama métodos Java a partir do código nativo
-keep class com.arthenica.ffmpegkit.** { *; }
-keep class com.arthenica.smartexception.** { *; }
-dontwarn com.arthenica.**
