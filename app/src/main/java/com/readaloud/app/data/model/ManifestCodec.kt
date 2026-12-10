package com.readaloud.app.data.model

import com.google.gson.GsonBuilder
import com.google.gson.annotations.SerializedName
import com.readaloud.app.text.TextPipeline

/**
 * manifest 的 JSON 编解码。
 *
 * 契约（assets/manifest.schema.json）：严格三字段、snake_case、秒、3 位小数。
 * 端侧新增信息（sample_rate / engine / model_id）只进 `audio_cache` 表，不写进 manifest。
 */
object ManifestCodec {

    data class ManifestDto(
        @SerializedName("paragraph_id") val paragraphId: String,
        @SerializedName("start") val start: Double,
        @SerializedName("duration") val duration: Double,
    )

    private val gson = GsonBuilder().setPrettyPrinting().create()

    fun encode(entries: List<TextPipeline.ManifestEntry>): String =
        gson.toJson(entries.map { ManifestDto(it.paragraphId, it.start, it.duration) })

    fun decode(json: String): List<TextPipeline.ManifestEntry> {
        if (json.isBlank()) return emptyList()
        val array = gson.fromJson(json, Array<ManifestDto>::class.java) ?: return emptyList()
        return array.map { TextPipeline.ManifestEntry(it.paragraphId, it.start, it.duration) }
    }
}
