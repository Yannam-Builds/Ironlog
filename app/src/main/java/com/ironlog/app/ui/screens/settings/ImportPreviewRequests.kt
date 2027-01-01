package com.ironlog.app.ui.screens.settings

/** Main-thread ownership of asynchronous file reads and unit re-previews. */
internal class ImportPreviewRequests {
    class Request internal constructor(val generation: Long, val source: String, val weightUnit: String)

    private var generation = 0L

    fun begin(source: String, weightUnit: String): Request = Request(++generation, source, weightUnit)

    fun invalidate() { generation++ }

    fun owns(request: Request): Boolean = request.generation == generation

    fun isCurrent(request: Request, source: String, weightUnit: String): Boolean =
        owns(request) && request.source == source && request.weightUnit == weightUnit
}
