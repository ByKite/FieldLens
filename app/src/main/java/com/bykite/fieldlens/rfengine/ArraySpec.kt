package com.bykite.fieldlens.rfengine

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import java.io.StringWriter

/** FieldLens Array Spec v1. Read the whole document before replacing the active array. */
internal object ArraySpec {
    fun decode(json: String): Pair<String, List<AntennaElement>> {
        require(json.length <= 65536) { "JSON 超过 65536 字符" }
        var name = "Custom Array"
        val elements = mutableListOf<AntennaElement>()
        JsonReader(json.reader()).use { reader ->
            reader.fields { key ->
                when (key) {
                    "name" -> {
                        require(reader.peek() == JsonToken.STRING) { "name 必须是字符串" }
                        name = reader.nextString().trim()
                        require(name.length in 1..64 && name.none { it.isISOControl() }) { "名称需为 1–64 个可显示字符" }
                    }
                    "elements" -> {
                        reader.beginArray()
                        while (reader.hasNext()) {
                            require(elements.size < 128) { "最多支持 128 个阵元" }
                            elements.add(reader.element())
                        }
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
            }
            require(reader.peek() == JsonToken.END_DOCUMENT) { "JSON 末尾存在多余内容" }
        }
        require(elements.isNotEmpty()) { "elements 不能为空" }
        require(elements.any { it.amplitude > 0f }) { "至少一个阵元的幅度需大于零" }
        return name to elements
    }

    private inline fun JsonReader.fields(read: (String) -> Unit) {
        beginObject()
        val seen = mutableSetOf<String>()
        while (hasNext()) {
            val key = nextName()
            require(seen.add(key)) { "JSON 包含重复字段" }
            read(key)
        }
        endObject()
    }

    private fun JsonReader.element(): AntennaElement {
        val values = mutableMapOf<String, Float>()
        fields { key ->
            when (key) {
                "x", "y", "z", "amp", "phaseDeg" -> {
                    require(peek() == JsonToken.NUMBER) { "$key 必须是数字" }
                    val n = nextDouble()
                    require(n.isFinite()) { "$key 超出数值范围" }
                    when (key) {
                        "amp" -> require(n in 0.0..10.0) { "幅度必须在 0–10 之间" }
                        "x", "y", "z" -> require(n in -10.0..10.0) { "$key 超出 ±10λ" }
                    }
                    values[key] = if (key == "phaseDeg") Math.toRadians(n % 360.0).toFloat() else n.toFloat()
                }
                else -> skipValue()
            }
        }
        return AntennaElement(
            requireNotNull(values["x"]) { "缺少 x" }, values["y"] ?: 0f,
            requireNotNull(values["z"]) { "缺少 z" }, values["amp"] ?: 1f,
            values["phaseDeg"] ?: 0f,
        )
    }

    fun encode(name: String, elements: List<AntennaElement>): String {
        val out = StringWriter()
        JsonWriter(out).use { writer ->
            writer.setIndent("  ")
            writer.beginObject().name("name").value(name).name("elements").beginArray()
            for (e in elements) {
                writer.beginObject()
                writer.setIndent("")
                writer.name("x").value(e.xLambda).name("y").value(e.yLambda)
                    .name("z").value(e.zLambda).name("amp").value(e.amplitude)
                    .name("phaseDeg").value(Math.toDegrees(e.phaseRad.toDouble())).endObject()
                writer.setIndent("  ")
            }
            writer.endArray().endObject()
        }
        return out.toString()
    }
}
