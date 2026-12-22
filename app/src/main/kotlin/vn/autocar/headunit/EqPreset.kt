package vn.autocar.headunit

import kotlin.math.ln

/** Đường cong EQ theo tần số, để một preset dùng được cho máy có 5, 6 hay 10 băng tần. */
class EqPreset(val id: String, val label: String, private vararg val points: Pair<Int, Float>) {
    /** Độ lợi (dB) tại [hz], nội suy theo thang log. */
    fun gainAt(hz: Double): Float {
        if (hz <= points.first().first) return points.first().second
        if (hz >= points.last().first) return points.last().second
        val i = points.indexOfFirst { it.first >= hz }
        val (f0, g0) = points[i - 1]
        val (f1, g1) = points[i]
        val t = (ln(hz / f0) / ln(f1.toDouble() / f0)).toFloat()
        return g0 + t * (g1 - g0)
    }

    companion object {
        const val CUSTOM = "custom"
        val ALL = listOf(
            EqPreset("flat", "Phẳng", 60 to 0f, 14000 to 0f),
            EqPreset("rock", "Rock", 60 to 5f, 230 to 3f, 910 to -1f, 3600 to 3f, 14000 to 5f),
            EqPreset("pop", "Pop", 60 to -1f, 230 to 2f, 910 to 4f, 3600 to 2f, 14000 to -1f),
            EqPreset("bolero", "Bolero", 60 to 2f, 230 to 1f, 910 to 3f, 3600 to 3f, 14000 to 1f),
            EqPreset("edm", "EDM", 60 to 6f, 230 to 3f, 910 to 0f, 3600 to 2f, 14000 to 4f),
            EqPreset("bass", "Bass mạnh", 60 to 7f, 230 to 4f, 910 to 0f, 14000 to 0f),
            EqPreset("vocal", "Giọng nói", 60 to -4f, 230 to 0f, 910 to 4f, 3600 to 4f, 14000 to 0f),
        )
        fun byId(id: String?) = ALL.firstOrNull { it.id == id }
    }
}