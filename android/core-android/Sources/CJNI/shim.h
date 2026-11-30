// The NDK's JNI header, from the sysroot the Swift SDK for Android builds against.
// Not on Linux hosts, where `swift test` builds this package without the JNI exports.
#ifdef __ANDROID__
#include <jni.h>
#endif
