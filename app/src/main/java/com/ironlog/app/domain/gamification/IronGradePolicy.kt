package com.ironlog.app.domain.gamification

/** Shared product gates for earned grades and their explanation in the Achievement Atlas. */
internal fun gradeMinimumIntegrity(grade: IronGrade): Double? = when {
    grade.ordinal >= IronGrade.APEX.ordinal -> 0.95
    grade.ordinal >= IronGrade.OBSIDIAN.ordinal -> 0.88
    else -> null
}

internal fun gradeMinimumBalance(grade: IronGrade): Int? =
    300.takeIf { grade.ordinal >= IronGrade.IRIDIUM.ordinal }
