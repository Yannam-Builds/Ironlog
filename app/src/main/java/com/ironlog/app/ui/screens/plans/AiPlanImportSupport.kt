package com.ironlog.app.ui.screens.plans

import com.ironlog.app.data.model.PlanExerciseInput
import com.ironlog.app.domain.ai.AI_PLAN_TRACKING_TYPE_OPTIONS
import org.json.JSONObject

internal fun buildAiPlanPrompt(
    daysPerWeek: Int,
    g: String,
    sessionDuration: String,
    cardioNote: String,
    eqList: String,
    exerciseCatalogMarkdown: String,
): String {
    return """
You are a professional strength & conditioning coach. Create a ${daysPerWeek}-day-per-week training plan optimised for ${g}. Each session should be around ${sessionDuration} minutes. ${cardioNote}

AVAILABLE EQUIPMENT: ${eqList}

OUTPUT RULES - read carefully:
1. Respond ONLY with a single JSON object. No markdown code fences, no prose, no comments.
2. The JSON must match this exact schema:

{
  "version": 1,
  "type": "ironlog_plan",
  "exportedAt": "<ISO timestamp>",
  "plan": {
    "name": "<plan name>",
    "days": [
      {
        "name": "<day label e.g. Push / Pull / Legs A>",
        "color": "<hex color e.g. #FF4500>",
        "exercises": [
          {
            "exerciseName": "<name - from library OR a new exercise you invent>",
            "primaryMuscle": "<muscle group - required if exercise is NOT in the library>",
            "secondaryMuscles": ["<secondary muscle group names - optional, include for new exercises>"],
            "equipment": "<equipment type - required if exercise is NOT in the library>",
            "category": "<strength | cardio | stretching - required if exercise is NOT in the library>",
            "trackingType": "<${AI_PLAN_TRACKING_TYPE_OPTIONS} - optional, include for new exercises>",
            "movementPattern": "<hinge | squat | push | pull | carry | lunge | rotation | isolation | conditioning - optional, include for new exercises>",
            "difficulty": "<beginner | intermediate | advanced | expert - optional, include for new exercises>",
            "isBodyweight": <true | false - optional, set true only for bodyweight exercises>,
            "sets": <number>,
            "reps": "<rep range e.g. 8-12>",
            "restSeconds": <seconds between sets>,
            "supersetGroup": null,
            "isWarmup": false,
            "notes": ""
          }
        ]
      }
    ]
  }
}

3. Prefer exercise names from the compact exercise catalog provided below. If no suitable exercise exists, invent a clear descriptive name and MUST include primaryMuscle, secondaryMuscles, equipment, category, trackingType, movementPattern, difficulty, and isBodyweight so Ironlog can add it to the exercise library.
4. Include 4-7 exercises per day. Do not add warmup exercises or warmup sets. Every exercise must use "isWarmup": false.
5. Use these day colors: Push #FF4500, Pull #0080FF, Legs #00C170, Upper #A020F0, Full Body #FF8C00, other days use #888888.
6. restSeconds: compound lifts 120-180s, isolation 60-90s.
7. Valid primaryMuscle values: Chest, Back, Shoulders, Biceps, Triceps, Quads, Hamstrings, Glutes, Calves, Core, Forearms, Traps, Cardio.
8. Valid equipment values: Barbell, Dumbbell, Cable, Machine, Bodyweight, Band, Kettlebell, Other.
9. For ${g} training: prefer movementPatterns that match the goal (e.g. hinge/squat/push/pull compounds for Strength, higher isolation volume for Hypertrophy, mixed patterns for General Fitness).

Compact exercise catalog:
$exerciseCatalogMarkdown

Generate the plan now. Output ONLY the JSON object.
""".trimIndent()
}

internal fun parseAiPlanExercise(ex: JSONObject, matchedId: String?): PlanExerciseInput = PlanExerciseInput(
    exerciseId = matchedId,
    name = ex.optString("exerciseName", "Unknown"),
    sets = ex.optInt("sets", 3),
    reps = ex.optString("reps", "10"),
    restSeconds = ex.optInt("restSeconds", 90),
    supersetGroup = if (ex.isNull("supersetGroup")) null else ex.optString("supersetGroup").takeIf { it.isNotBlank() },
    isWarmup = ex.optBoolean("isWarmup", false),
    notes = ex.optString("notes", ""),
)
