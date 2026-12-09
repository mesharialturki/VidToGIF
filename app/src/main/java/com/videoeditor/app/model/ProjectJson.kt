package com.videoeditor.app.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Converts projects to and from JSON for drafts. Unknown or missing fields fall back to defaults,
 * so drafts saved by older versions still open.
 */
object ProjectJson {
    private const val VERSION = 1

    fun toJson(p: Project): String = JSONObject().apply {
        put("version", VERSION)
        put("id", p.id)
        put("name", p.name)
        put("createdAt", p.createdAt)
        put("updatedAt", p.updatedAt)
        put("canvas", JSONObject().put("aspect", p.canvas.aspect.name).put("background", p.canvas.background.name).put("fill", p.canvas.fill))
        put("clips", JSONArray(p.clips.map(::clipJson)))
        put("texts", JSONArray(p.textLayers.map(::textJson)))
        put("stickers", JSONArray(p.stickerLayers.map(::stickerJson)))
        put("overlays", JSONArray(p.overlayVideos.map(::overlayJson)))
        put("audio", JSONArray(p.audioTracks.map(::audioJson)))
    }.toString()

    fun fromJson(json: String): Project {
        val o = JSONObject(json)
        val canvas = o.optJSONObject("canvas")
        return Project(
            id = o.getString("id"),
            name = o.optString("name", "My video"),
            createdAt = o.optLong("createdAt"),
            updatedAt = o.optLong("updatedAt"),
            canvas = Canvas(
                aspect = enumOr(canvas?.optString("aspect"), Aspect.ORIGINAL),
                background = enumOr(canvas?.optString("background"), Background.BLUR),
                fill = canvas?.optBoolean("fill") ?: false,
            ),
            clips = o.optJSONArray("clips").objects().map(::clip),
            textLayers = o.optJSONArray("texts").objects().map(::text),
            stickerLayers = o.optJSONArray("stickers").objects().map(::sticker),
            overlayVideos = o.optJSONArray("overlays").objects().map(::overlay),
            audioTracks = o.optJSONArray("audio").objects().map(::audio),
        )
    }

    /* ---------- Clips ---------- */

    private fun clipJson(c: Clip) = JSONObject().apply {
        put("id", c.id); put("uri", c.uri); put("kind", c.kind.name); put("name", c.name)
        put("sourceDurationUs", c.sourceDurationUs); put("width", c.width); put("height", c.height); put("hasAudio", c.hasAudio)
        put("trimStartUs", c.trimStartUs); put("trimEndUs", c.trimEndUs); put("speed", c.speed.toDouble()); put("volume", c.volume.toDouble())
        put("rotation", c.rotation); put("flipH", c.flipHorizontal); put("flipV", c.flipVertical)
        put("filter", c.filter); put("filterStrength", c.filterStrength.toDouble())
        put("adjust", JSONObject().put("brightness", c.adjust.brightness.toDouble()).put("contrast", c.adjust.contrast.toDouble())
            .put("saturation", c.adjust.saturation.toDouble()).put("warmth", c.adjust.warmth.toDouble()).put("tint", c.adjust.tint.toDouble()))
        put("transitionIn", c.transitionIn.name)
    }

    private fun clip(o: JSONObject): Clip {
        val a = o.optJSONObject("adjust")
        return Clip(
            id = o.getString("id"), uri = o.getString("uri"), kind = enumOr(o.optString("kind"), MediaKind.VIDEO), name = o.optString("name"),
            sourceDurationUs = o.getLong("sourceDurationUs"), width = o.getInt("width"), height = o.getInt("height"), hasAudio = o.optBoolean("hasAudio", true),
            trimStartUs = o.optLong("trimStartUs"), trimEndUs = o.optLong("trimEndUs", o.getLong("sourceDurationUs")),
            speed = o.optDouble("speed", 1.0).toFloat(), volume = o.optDouble("volume", 1.0).toFloat(),
            rotation = o.optInt("rotation"), flipHorizontal = o.optBoolean("flipH"), flipVertical = o.optBoolean("flipV"),
            filter = o.optString("filter", Filters.NONE), filterStrength = o.optDouble("filterStrength", 1.0).toFloat(),
            adjust = Adjustments(
                brightness = a.float("brightness"), contrast = a.float("contrast"), saturation = a.float("saturation"),
                warmth = a.float("warmth"), tint = a.float("tint"),
            ),
            transitionIn = enumOr(o.optString("transitionIn"), Transition.NONE),
        )
    }

    /* ---------- Layers ---------- */

    private fun transformJson(t: Transform) = JSONObject().put("x", t.x.toDouble()).put("y", t.y.toDouble())
        .put("width", t.width.toDouble()).put("rotation", t.rotation.toDouble()).put("opacity", t.opacity.toDouble())

    private fun transform(o: JSONObject?) = if (o == null) Transform() else Transform(
        x = o.optDouble("x", 0.5).toFloat(), y = o.optDouble("y", 0.5).toFloat(), width = o.optDouble("width", 0.5).toFloat(),
        rotation = o.optDouble("rotation", 0.0).toFloat(), opacity = o.optDouble("opacity", 1.0).toFloat(),
    )

    private fun keyframesJson(k: List<Keyframe>) = JSONArray(k.map { JSONObject().put("t", it.timeUs).put("transform", transformJson(it.transform)) })

    private fun keyframes(a: JSONArray?) = a.objects().map { Keyframe(it.getLong("t"), transform(it.optJSONObject("transform"))) }

    private fun JSONObject.putLayer(l: Layer) = apply {
        put("id", l.id); put("startUs", l.startUs); put("transform", transformJson(l.transform)); put("keyframes", keyframesJson(l.keyframes))
    }

    private fun textJson(t: TextLayer) = JSONObject().putLayer(t).put("endUs", t.endUs).put("text", t.text).put("font", t.font.name)
        .put("effect", t.effect.name).put("color", t.color).put("accentColor", t.accentColor)

    private fun text(o: JSONObject) = TextLayer(
        id = o.getString("id"), startUs = o.getLong("startUs"), endUs = o.getLong("endUs"), transform = transform(o.optJSONObject("transform")),
        keyframes = keyframes(o.optJSONArray("keyframes")), text = o.optString("text"), font = enumOr(o.optString("font"), FontStyle.BOLD),
        effect = enumOr(o.optString("effect"), TextEffect.OUTLINE), color = o.optInt("color", -1), accentColor = o.optInt("accentColor", 0xFF000000.toInt()),
    )

    private fun stickerJson(s: StickerLayer) = JSONObject().putLayer(s).put("endUs", s.endUs)
        .put("emoji", s.emoji ?: JSONObject.NULL).put("imageUri", s.imageUri ?: JSONObject.NULL)

    private fun sticker(o: JSONObject) = StickerLayer(
        id = o.getString("id"), startUs = o.getLong("startUs"), endUs = o.getLong("endUs"), transform = transform(o.optJSONObject("transform")),
        keyframes = keyframes(o.optJSONArray("keyframes")), emoji = o.optStringOrNull("emoji"), imageUri = o.optStringOrNull("imageUri"),
    )

    private fun overlayJson(v: OverlayVideo) = JSONObject().putLayer(v).put("uri", v.uri).put("name", v.name)
        .put("sourceDurationUs", v.sourceDurationUs).put("width", v.width).put("height", v.height).put("hasAudio", v.hasAudio)
        .put("trimStartUs", v.trimStartUs).put("trimEndUs", v.trimEndUs).put("volume", v.volume.toDouble())
        .put("chroma", v.chromaKey?.let { JSONObject().put("color", it.color).put("strength", it.strength.toDouble()).put("softness", it.softness.toDouble()) } ?: JSONObject.NULL)

    private fun overlay(o: JSONObject): OverlayVideo {
        val chroma = o.optJSONObject("chroma")
        return OverlayVideo(
            id = o.getString("id"), startUs = o.getLong("startUs"), transform = transform(o.optJSONObject("transform")),
            keyframes = keyframes(o.optJSONArray("keyframes")), uri = o.getString("uri"), name = o.optString("name"),
            sourceDurationUs = o.getLong("sourceDurationUs"), width = o.getInt("width"), height = o.getInt("height"), hasAudio = o.optBoolean("hasAudio", true),
            trimStartUs = o.optLong("trimStartUs"), trimEndUs = o.optLong("trimEndUs", o.getLong("sourceDurationUs")), volume = o.optDouble("volume", 1.0).toFloat(),
            chromaKey = chroma?.let { ChromaKey(it.optInt("color", 0xFF00FF00.toInt()), it.optDouble("strength", 0.4).toFloat(), it.optDouble("softness", 0.1).toFloat()) },
        )
    }

    /* ---------- Audio ---------- */

    private fun audioJson(a: AudioTrack) = JSONObject().put("id", a.id).put("kind", a.kind.name).put("uri", a.uri).put("name", a.name)
        .put("sourceDurationUs", a.sourceDurationUs).put("startUs", a.startUs).put("trimStartUs", a.trimStartUs).put("trimEndUs", a.trimEndUs)
        .put("volume", a.volume.toDouble()).put("fadeInUs", a.fadeInUs).put("fadeOutUs", a.fadeOutUs)

    private fun audio(o: JSONObject) = AudioTrack(
        id = o.getString("id"), kind = enumOr(o.optString("kind"), AudioKind.MUSIC), uri = o.getString("uri"), name = o.optString("name"),
        sourceDurationUs = o.getLong("sourceDurationUs"), startUs = o.optLong("startUs"), trimStartUs = o.optLong("trimStartUs"),
        trimEndUs = o.optLong("trimEndUs", o.getLong("sourceDurationUs")), volume = o.optDouble("volume", 1.0).toFloat(),
        fadeInUs = o.optLong("fadeInUs"), fadeOutUs = o.optLong("fadeOutUs"),
    )

    /* ---------- Helpers ---------- */

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    private fun JSONObject?.float(key: String): Float = this?.optDouble(key, 0.0)?.toFloat() ?: 0f

    private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key) || !has(key)) null else optString(key)

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback
}
