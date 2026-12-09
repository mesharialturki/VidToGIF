package com.videoeditor.app.model

/** Builders for test projects. */
object TestData {
    fun clip(seconds: Double, name: String = "clip", width: Int = 1080, height: Int = 1920) = Clip(
        uri = "content://test/$name",
        name = name,
        sourceDurationUs = (seconds * US_PER_SECOND).toLong(),
        width = width,
        height = height,
    )

    fun project(vararg seconds: Double) = Project(clips = seconds.mapIndexed { i, s -> clip(s, "clip$i") })
}
