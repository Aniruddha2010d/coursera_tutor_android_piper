package com.tutor.coursera

object RustBridge {
    init {
        System.loadLibrary("coursera_core")
    }

    external fun nativePreparePiperSentences(rawText: String): String
    external fun nativePreparePiperSentencesForSubject(rawText: String, subject: String): String
    external fun nativeValidateCourseJson(rawJson: String): String
    external fun nativeFetchCourseUrl(url: String): String
    external fun nativeExtractPiperTarBz2(tarBz2Path: String, destDir: String): String
    external fun nativeExtractCourseZip(zipPath: String, destDir: String): String
}
