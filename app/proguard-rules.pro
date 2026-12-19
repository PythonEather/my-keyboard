# Сервис клавиатуры и экран настроек вызываются системой по имени
-keep class com.expressive.keyboard.ComposeKeyboardService { *; }
-keep class com.expressive.keyboard.MainActivity { *; }
-keepclasseswithmembers class com.expressive.keyboard.MeshAtlas { native <methods>; }
-keepclasseswithmembers class com.expressive.keyboard.MeshReduce { native <methods>; }
-keepclasseswithmembers class com.expressive.keyboard.MeshBoolean { native <methods>; }

# OkHttp (через Coil) ссылается на необязательные TLS-провайдеры
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**

-keep class com.expressive.keyboard.QuickJsPluginRuntime {
    native <methods>;
    byte[] dispatchHost(int, byte[]);
}
# The native Lua runtime calls dispatchHost by name from C (JNI): without this rule R8 removes it as unused
-keep class com.expressive.keyboard.LuaPluginRuntime {
    native <methods>;
    java.lang.Object dispatchHost(int, java.lang.Object[]);
    java.lang.Object dispatchHostFlat(int, byte[], double[], char[], int);
}
# beta 66: the syntax checks (syntax_lua.c, syntax_js.c) are found by name
-keep class com.expressive.keyboard.NativeSyntax {
    native <methods>;
}
# plugin_lua.c builds and reads these classes by name (constructors and fields): keep them exactly as they are
-keep class com.expressive.keyboard.LuaMap { *; }
-keep class com.expressive.keyboard.LuaHostRef { *; }
-keep class com.expressive.keyboard.LuaFnRef { *; }
-keep class com.expressive.keyboard.LuaJsonText { *; }
-keep class com.expressive.keyboard.LuaHostError { *; }
-dontwarn java.beans.**
-dontwarn javax.lang.model.**
-dontwarn jdk.dynalink.**
-dontwarn java.awt.**
-dontwarn javax.swing.**

# SDK Anthropic (исправление текста Claude): Jackson сериализует модели запросов через рефлексию —
# без этих правил R8 переименовывает классы и запрос не собирается («JsonMissing cannot be serialized»)
-keep class com.anthropic.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class kotlin.Metadata { *; }
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.hc.**
-dontwarn com.anthropic.**
-dontwarn java.lang.reflect.AnnotatedParameterizedType
-dontwarn java.lang.reflect.AnnotatedType

# kb.physics: JNI looks these static native methods up by name (kb_physics_jni.cpp)
-keep class com.expressive.keyboard.PhysicsNative {
    native <methods>;
}

# kb.nav: JNI looks these static native methods up by name (kb_nav_jni.cpp)
-keep class com.expressive.keyboard.NavNative {
    native <methods>;
}

# path tracing test (12.2.0 beta 76): JNI looks these static native methods up by name (kb_pt_jni.cpp)
-keep class com.expressive.keyboard.PtNative {
    native <methods>;
}

# kb.bake: JNI looks these static native methods up by name (kb_bake_jni.cpp)
-keep class com.expressive.keyboard.BakeNative {
    native <methods>;
}
