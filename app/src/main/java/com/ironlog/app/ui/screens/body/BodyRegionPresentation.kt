package com.ironlog.app.ui.screens.body

internal data class BodyRegionPresentation(val key: String, val label: String, val group: String)
internal val BODY_REGIONS = listOf(
    BodyRegionPresentation("chest", "Chest", "Push"),
    BodyRegionPresentation("upperChest", "Upper chest", "Push"),
    BodyRegionPresentation("midChest", "Chest · sternocostal portion", "Push"),
    BodyRegionPresentation("lowerChest", "Lower chest", "Push"),
    BodyRegionPresentation("lats", "Lats", "Pull"),
    BodyRegionPresentation("upperBack", "Upper back", "Pull"),
    BodyRegionPresentation("traps", "Traps", "Pull"),
    BodyRegionPresentation("spinalErectors", "Spinal erectors", "Pull"),
    BodyRegionPresentation("frontDelts", "Front delts", "Shoulders"),
    BodyRegionPresentation("sideDelts", "Side delts", "Shoulders"),
    BodyRegionPresentation("rearDelts", "Rear delts", "Shoulders"),
    BodyRegionPresentation("biceps", "Biceps", "Arms"),
    BodyRegionPresentation("bicepsLong", "Biceps · long head", "Arms"),
    BodyRegionPresentation("bicepsShort", "Biceps · short head", "Arms"),
    BodyRegionPresentation("brachialis", "Brachialis", "Arms"),
    BodyRegionPresentation("triceps", "Triceps", "Arms"),
    BodyRegionPresentation("tricepsLong", "Triceps · long head", "Arms"),
    BodyRegionPresentation("tricepsLateral", "Triceps · lateral head", "Arms"),
    BodyRegionPresentation("tricepsMedial", "Triceps · medial head", "Arms"),
    BodyRegionPresentation("forearms", "Forearms", "Arms"),
    BodyRegionPresentation("abs", "Abs", "Core"),
    BodyRegionPresentation("upperAbs", "Upper abs", "Core"),
    BodyRegionPresentation("lowerAbs", "Lower abs", "Core"),
    BodyRegionPresentation("obliques", "Obliques", "Core"),
    BodyRegionPresentation("quads", "Quads", "Legs"),
    BodyRegionPresentation("hamstrings", "Hamstrings", "Legs"),
    BodyRegionPresentation("glutes", "Glutes", "Legs"),
    BodyRegionPresentation("calves", "Calves", "Legs"),
    BodyRegionPresentation("adductors", "Adductors", "Legs"),
    BodyRegionPresentation("abductors", "Abductors", "Legs"),
)
internal fun bodyPainRegions(flags: Set<String>): Set<String> =
    com.ironlog.app.domain.intelligence.bodyRecoveryPainRegions(flags)
