// JNI side of kb_pt: com.expressive.keyboard.PtNative. The result array is copied out once, after the run.
#include <jni.h>

#include <vector>

#include "kb_pt.h"

#define FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_expressive_keyboard_PtNative_##name

// blocks until the run ends (seconds), so call it from a thread of your own
FN(jint, run)(JNIEnv* e, jclass, jint seconds, jint threads, jdoubleArray out) {
    if (!out) return -1;
    const jsize n = e->GetArrayLength(out);
    std::vector<double> buf(static_cast<size_t>(n), 0.0);
    const int r = kbpt::run(seconds, threads, buf.data(), static_cast<int>(n));
    if (r >= 0) e->SetDoubleArrayRegion(out, 0, n, buf.data());
    return r;
}

FN(void, cancel)(JNIEnv*, jclass) { kbpt::cancel(); }

FN(jlong, elapsedMs)(JNIEnv*, jclass) { return static_cast<jlong>(kbpt::elapsedMs()); }
