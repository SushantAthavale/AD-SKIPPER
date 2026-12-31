package com.example.ytskipper

object ReleaseNotes {
    val VERSION: String = BuildConfig.VERSION_NAME

    data class Feature(val title: String, val detail: String)

    val features = listOf(
        Feature(
            "Train any app",
            "Add a non-sensitive app from Apps, then switch it between Off, Practice, and Auto-skip in Train \u2192 More ads."
        ),
        Feature(
            "See the agent learn",
            "A confidence ring shows reviews to a rule, then Rule ready with the live match score."
        ),
        Feature(
            "Undo a wrong tap",
            "Tap Wrong tap on the status notification within two minutes to mark a skip wrong and retrain instantly."
        ),
        Feature(
            "Refined interface",
            "A cleaner Train screen and calmer hero surfaces across light and dark themes."
        )
    )
}
