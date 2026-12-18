# EchoRead proguard rules
# JNI native methods must keep their names
-keepclasseswithmembernames class * {
    native <methods>;
}