package com.ironlog.app.ui.screens.body

import android.graphics.Color
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

internal data class AtlasGlScene(
    val mesh: AtlasGlMesh,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val colors: Map<String, Int> = emptyMap(),
    val pain: Set<String> = emptySet(),
    val selected: String? = null,
    val background: Int,
    val detail: Int,
    val accent: Int,
)

/**
 * Only the latest immutable scene crosses from the UI to the GL thread. The offscreen alpha
 * byte stores surface IDs. The outline pass and taps read exactly the same visible
 * fragments, so even a turned, zoomed figure cannot select a hidden muscle.
 */
internal class AtlasGlRenderer(private val onError: () -> Unit) : GLSurfaceView.Renderer {
    @Volatile private var scene: AtlasGlScene? = null
    private var displayed: AtlasGlMesh? = null
    private var failed = false
    private var width = 0
    private var height = 0
    private var uploaded: AtlasGlMesh? = null
    private val buffers = IntArray(2)
    private val frame = IntArray(1)
    private val texture = IntArray(1)
    private val depth = IntArray(1)
    private val pixel = ByteBuffer.allocateDirect(4)
    private val quad = ByteBuffer.allocateDirect(8 * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
        .asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); rewind() }

    private var surfaceProgram = 0
    private var rotation = 0
    private var projection = 0
    private var paletteLocation = 0
    private val palette = FloatArray(4 * ATLAS_PALETTE_SIZE)
    private var hatch = 0
    private var edgeProgram = 0
    private var texel = 0
    private var paper = 0

    fun submit(next: AtlasGlScene): Boolean {
        if (scene == next) return false
        scene = next
        return true
    }

    fun pick(x: Float, y: Float): String? {
        val source = displayed ?: return null
        if (x !in 0f..1f || y !in 0f..1f) return null
        val col = (x * width).toInt().coerceAtMost(width - 1)
        val row = height - 1 - (y * height).toInt().coerceAtMost(height - 1)
        glBindFramebuffer(GL_FRAMEBUFFER, frame[0])
        glReadPixels(col, row, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        if (glGetError() != GL_NO_ERROR) return null
        val part = (pixel.get(3).toInt() and 127) - FIRST_MUSCLE
        return source.parts.getOrNull(part)?.id?.takeIf { it.isNotEmpty() }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) = guarded {
        // All handles belong to this EGL context. Keep only the CPU inputs on context loss.
        displayed = null
        uploaded = null
        width = 0
        height = 0
        surfaceProgram = program(SURFACE_VERTEX, SURFACE_FRAGMENT)
        rotation = glGetUniformLocation(surfaceProgram, "rotation")
        projection = glGetUniformLocation(surfaceProgram, "projection")
        paletteLocation = glGetUniformLocation(surfaceProgram, "palette[0]")
        hatch = glGetUniformLocation(surfaceProgram, "hatch")
        edgeProgram = program(EDGE_VERTEX, EDGE_FRAGMENT)
        texel = glGetUniformLocation(edgeProgram, "texel")
        paper = glGetUniformLocation(edgeProgram, "paper")
        glGenBuffers(2, buffers, 0)
        glGenFramebuffers(1, frame, 0)
        glGenTextures(1, texture, 0)
        glGenRenderbuffers(1, depth, 0)
        glDisable(GL_DITHER)
        glDepthFunc(GL_LEQUAL)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) = guarded {
        displayed = null
        this.width = width
        this.height = height
        if (width <= 0 || height <= 0) return@guarded
        glViewport(0, 0, width, height)
        glBindTexture(GL_TEXTURE_2D, texture[0])
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
        glBindRenderbuffer(GL_RENDERBUFFER, depth[0])
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT16, width, height)
        glBindFramebuffer(GL_FRAMEBUFFER, frame[0])
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture[0], 0)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth[0])
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE)
        val bits = IntArray(1)
        glGetIntegerv(GL_ALPHA_BITS, bits, 0)
        check(bits[0] >= 8) { "Atlas requires 8-bit surface IDs" }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    override fun onDrawFrame(gl: GL10?) = guarded {
        if (width <= 0 || height <= 0) return@guarded
        val view = scene
        val background = view?.background ?: Color.BLACK
        glClearColor(Color.red(background) / 255f, Color.green(background) / 255f, Color.blue(background) / 255f, 0f)
        if (view == null) {
            glClear(GL_COLOR_BUFFER_BIT)
            return@guarded
        }
        val source = view.mesh
        glBindFramebuffer(GL_FRAMEBUFFER, frame[0])
        glEnable(GL_DEPTH_TEST)
        glEnable(GL_CULL_FACE)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        glUseProgram(surfaceProgram)
        glBindBuffer(GL_ARRAY_BUFFER, buffers[0])
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[1])
        if (uploaded !== source) upload(source)
        glEnableVertexAttribArray(0)
        glEnableVertexAttribArray(1)
        val yaw = Math.toRadians(view.yaw.toDouble()).toFloat()
        val pitch = Math.toRadians(view.pitch.toDouble()).toFloat()
        // A 15-degree pitch can project the toes 517 units from the pivot.
        val scale = minOf(width / 528f, height / 1040f) * view.zoom
        glUniform4f(rotation, cos(yaw), sin(yaw), cos(pitch), sin(pitch))
        glUniform4f(projection, 2f * scale / width, 2f * scale / height, 2f * view.panX, -2f * view.panY)
        // The normalised alpha channel encodes the tap ID. Its sign carries the pain flag
        // to the shader without consuming an extra vertex attribute or fragment uniform.
        for ((i, part) in source.parts.withIndex()) {
            val muscle = part.role == "muscle"
            val selected = muscle && part.id == view.selected
            val flagged = muscle && part.id in view.pain
            val color = when {
                selected && !flagged -> view.accent
                muscle -> view.colors[part.id] ?: view.detail
                part.role == "detail" -> view.detail
                else -> background
            }
            val gain = (if (muscle && view.selected != null && !selected && !flagged) .86f else 1f) / 255f
            val code = if (muscle) FIRST_MUSCLE + i + (if (selected) 128 else 0) else 1
            palette[4 * i] = Color.red(color) * gain
            palette[4 * i + 1] = Color.green(color) * gain
            palette[4 * i + 2] = Color.blue(color) * gain
            palette[4 * i + 3] = (if (flagged) -code else code) / 255f
        }
        glUniform4fv(paletteLocation, source.parts.size, palette, 0)
        glUniform1f(hatch, 1f / (height / 75f).coerceIn(8f, 28f))
        var vertexOffset = 0
        var indexOffset = 0
        var count = 0
        for ((i, part) in source.parts.withIndex()) {
            if (part.firstVertex == 0) {
                glVertexAttribPointer(0, 4, GL_SHORT, false, STRIDE, vertexOffset)
                glVertexAttribPointer(1, 3, GL_SHORT, true, STRIDE, vertexOffset + 4 * Short.SIZE_BYTES)
            }
            count += part.indices.remaining()
            vertexOffset += part.vertices.remaining() * Short.SIZE_BYTES
            if (i == source.parts.lastIndex || source.parts[i + 1].firstVertex == 0) {
                glDrawElements(GL_TRIANGLES, count, GL_UNSIGNED_SHORT, indexOffset)
                indexOffset += count * Short.SIZE_BYTES
                count = 0
            }
        }
        glDisableVertexAttribArray(1)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glDisable(GL_DEPTH_TEST)
        glDisable(GL_CULL_FACE)
        glUseProgram(edgeProgram)
        glUniform2f(texel, 1f / width, 1f / height)
        glUniform3f(paper, Color.red(background) / 255f, Color.green(background) / 255f, Color.blue(background) / 255f)
        glBindTexture(GL_TEXTURE_2D, texture[0])
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, quad)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        displayed = source
    }

    private fun upload(source: AtlasGlMesh) {
        require(source.parts.size <= 128 - FIRST_MUSCLE)
        glBufferData(GL_ARRAY_BUFFER, source.parts.sumOf { it.vertices.remaining() } * Short.SIZE_BYTES, null, GL_STATIC_DRAW)
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, source.parts.sumOf { it.indices.remaining() } * Short.SIZE_BYTES, null, GL_STATIC_DRAW)
        var v = 0
        var i = 0
        for (part in source.parts) {
            val bytes = part.vertices.remaining() * Short.SIZE_BYTES
            val indexBytes = part.indices.remaining() * Short.SIZE_BYTES
            glBufferSubData(GL_ARRAY_BUFFER, v, bytes, part.vertices)
            glBufferSubData(GL_ELEMENT_ARRAY_BUFFER, i, indexBytes, part.indices)
            v += bytes
            i += indexBytes
        }
        uploaded = source
    }

    private inline fun guarded(block: () -> Unit) {
        if (failed) return
        try {
            block()
            val error = glGetError()
            check(error == GL_NO_ERROR) { "GL error $error" }
        } catch (e: RuntimeException) {
            failed = true
            displayed = null
            timber.log.Timber.e(e, "Could not render the muscle map")
            onError()
        }
    }

    private fun program(vertex: String, fragment: String): Int {
        val result = glCreateProgram()
        val status = IntArray(1)
        fun attach(type: Int, source: String) {
            val shader = glCreateShader(type)
            glShaderSource(shader, source)
            glCompileShader(shader)
            glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0)
            check(status[0] != 0) { glGetShaderInfoLog(shader) }
            glAttachShader(result, shader)
            glDeleteShader(shader)
        }
        attach(GL_VERTEX_SHADER, vertex)
        attach(GL_FRAGMENT_SHADER, fragment)
        glBindAttribLocation(result, 0, "position")
        glBindAttribLocation(result, 1, "normal")
        glLinkProgram(result)
        glGetProgramiv(result, GL_LINK_STATUS, status, 0)
        check(status[0] != 0) { glGetProgramInfoLog(result) }
        return result
    }

    private companion object {
        const val FIRST_MUSCLE = 2
        const val STRIDE = ATLAS_VERTEX_SHORTS * Short.SIZE_BYTES

        // Interpolate the surface direction rather than a pre-lit color. This keeps the
        // highlight continuous across triangles during rotation and at high zoom.
        const val SURFACE_VERTEX = """
            attribute vec4 position;
            attribute vec3 normal;
            uniform vec4 rotation, projection;
            uniform vec4 palette[$ATLAS_PALETTE_SIZE];
            varying mediump vec4 paint;
            varying mediump vec3 direction;
            vec3 rotate(vec3 p) {
                float z = rotation.x*p.z - rotation.y*p.x;
                return vec3(rotation.x*p.x + rotation.y*p.z,
                            rotation.z*p.y - rotation.w*z,
                            rotation.w*p.y + rotation.z*z);
            }
            void main() {
                vec3 p = rotate(position.xyz / 64.);
                paint = palette[int(position.w)];
                gl_Position = vec4(p.xy * projection.xy + projection.zw, -p.z / 600., 1.);
                direction = rotate(normal);
            }
        """
        const val SURFACE_FRAGMENT = """
            precision mediump float;
            varying mediump vec3 direction;
            varying mediump vec4 paint;
            uniform float hatch;
            void main() {
                vec3 n = normalize(direction);
                // High softbox, weaker opposite fill, and a narrow rim along the silhouette.
                float key = max(0., dot(n, vec3(-.48, .64, .60)));
                float fill = max(0., dot(n, vec3(.83, .20, .52)));
                float rim = 1. - clamp(n.z, 0., 1.);
                rim *= rim;
                float sheen = max(0., dot(n, vec3(-.268, .358, .894)));
                sheen *= sheen;
                sheen *= sheen;
                sheen *= sheen;
                float shade = .51 + .63 * key + .18 * fill + .16 * rim;
                vec3 rgb = paint.rgb;
                if (abs(paint.a) > .005) {
                    rgb = rgb * shade + vec3(.76, 1., .94) * (.135 * sheen * sheen + .052 * rim);
                } else {
                    // Keep the head, hands and joint surfaces quiet but readable at side angles.
                    rgb += vec3(.044 * key + .023 * fill + .025 * rim);
                }
                if (paint.a < 0.) {
                    float stripe = abs(fract((gl_FragCoord.x+gl_FragCoord.y)*hatch) - .5);
                    rgb = mix(rgb, vec3(1.), .58 * (1. - smoothstep(.08, .15, stripe)));
                }
                gl_FragColor = vec4(rgb,abs(paint.a));
            }
        """
        const val EDGE_VERTEX = """
            attribute vec2 position;
            void main() { gl_Position = vec4(position,0.,1.); }
        """
        const val EDGE_FRAGMENT = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform sampler2D image;
            uniform vec2 texel;
            uniform vec3 paper;
            void main() {
                vec2 uv = gl_FragCoord.xy * texel;
                vec4 center = texture2D(image, uv);
                if (center.a > .002) {
                    vec2 dx = vec2(texel.x, 0.);
                    vec2 dy = vec2(0., texel.y);
                    vec4 ids = vec4(texture2D(image,uv-dx).a, texture2D(image,uv+dx).a,
                                    texture2D(image,uv-dy).a, texture2D(image,uv+dy).a);
                    // Feather only the display. The tap buffer always keeps exact, unfiltered IDs.
                    vec4 boundary = step(vec4(.002), abs(ids - center.a));
                    float coverage = dot(boundary, vec4(.40));
                    vec3 ink = center.a > .5 ? vec3(.94,.94,1.) :
                        (center.a > .005 ? paper : mix(paper, vec3(.5), .34));
                    center.rgb = mix(center.rgb, ink, min(coverage, .92));
                }
                gl_FragColor = vec4(center.rgb,1.);
            }
        """
    }
}
