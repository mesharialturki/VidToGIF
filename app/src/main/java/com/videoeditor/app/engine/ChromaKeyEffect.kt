package com.videoeditor.app.engine

import android.content.Context
import android.graphics.Color
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import com.videoeditor.app.model.ChromaKey

/**
 * Green screen: makes pixels close to the key colour transparent, so the main video shows through.
 * Works in YCbCr colour space, comparing only colour (not brightness), which keeps shadows on the
 * green cloth from leaving patches behind.
 */
@UnstableApi
class ChromaKeyEffect(private val live: LiveProject, private val overlayId: String) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean) = ChromaKeyShaderProgram(live, overlayId, useHdr)
}

@UnstableApi
class ChromaKeyShaderProgram(
    private val live: LiveProject,
    private val overlayId: String,
    useHdr: Boolean,
) : BaseGlShaderProgram(/* useHighPrecisionColorComponents= */ useHdr, /* texturePoolCapacity= */ 1) {

    private val program: GlProgram = try {
        GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    } catch (e: GlUtil.GlException) {
        throw VideoFrameProcessingException(e)
    }

    init {
        program.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        val identity = GlUtil.create4x4IdentityMatrix()
        program.setFloatsUniform("uTransformationMatrix", identity)
        program.setFloatsUniform("uTexTransformationMatrix", identity)
    }

    override fun configure(inputWidth: Int, inputHeight: Int) = Size(inputWidth, inputHeight)

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val key = live.project.overlayVideos.firstOrNull { it.id == overlayId }?.chromaKey ?: ChromaKey(strength = 0f, softness = 0f)
        val (cb, cr) = cbCr(key.color)
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex= */ 0)
            program.setFloatsUniform("uKeyCbCr", floatArrayOf(cb, cr))
            program.setFloatUniform("uThreshold", thresholdFor(key.strength))
            program.setFloatUniform("uSoftness", 0.005f + key.softness * 0.15f)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            program.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        /** Maps the 0 … 1 "strength" slider to a colour distance. 0 removes nothing. */
        fun thresholdFor(strength: Float) = if (strength <= 0f) -1f else 0.02f + strength * 0.33f

        fun cbCr(color: Int): Pair<Float, Float> {
            val r = Color.red(color) / 255f
            val g = Color.green(color) / 255f
            val b = Color.blue(color) / 255f
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            return (b - y) * 0.565f to (r - y) * 0.713f
        }

        private const val VERTEX_SHADER = """#version 100
attribute vec4 aFramePosition;
uniform mat4 uTransformationMatrix;
uniform mat4 uTexTransformationMatrix;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = uTransformationMatrix * aFramePosition;
  vec4 texturePosition = vec4(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5, 0.0, 1.0);
  vTexSamplingCoord = (uTexTransformationMatrix * texturePosition).xy;
}"""

        private const val FRAGMENT_SHADER = """#version 100
precision mediump float;
uniform sampler2D uTexSampler;
uniform vec2 uKeyCbCr;
uniform float uThreshold;
uniform float uSoftness;
varying vec2 vTexSamplingCoord;
void main() {
  vec4 color = texture2D(uTexSampler, vTexSamplingCoord);
  float y = dot(color.rgb, vec3(0.299, 0.587, 0.114));
  vec2 cbCr = vec2((color.b - y) * 0.565, (color.r - y) * 0.713);
  float distanceToKey = distance(cbCr, uKeyCbCr);
  float alpha = smoothstep(uThreshold, uThreshold + uSoftness, distanceToKey);
  // Remove the green tint that the screen reflects onto edges ("spill").
  vec3 rgb = mix(vec3(y), color.rgb, clamp(alpha * 1.5, 0.0, 1.0));
  gl_FragColor = vec4(rgb, color.a * alpha);
}"""
    }
}
