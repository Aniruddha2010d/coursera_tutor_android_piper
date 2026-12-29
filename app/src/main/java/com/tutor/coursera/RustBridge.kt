package com.tutor.coursera

object RustBridge {
    init {
        System.loadLibrary("coursera_core")
    }

    external fun nativeDecompressGz(srcPath: String, dstPath: String): String
    external fun nativeInitAsr(asrPath: String, vadPath: String, lang: String): String
    external fun nativePushPcm(pcm: FloatArray): String
    external fun nativeFinishAsr(): String
    external fun nativeValidateCourseJson(rawJson: String): String
    external fun nativeFetchCourseUrl(url: String): String
}
