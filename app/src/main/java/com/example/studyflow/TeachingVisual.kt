package com.example.studyflow

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** Typed mathematical figures. No model-provided code, file paths or image URLs are executed. */
sealed interface TeachingVisual {
    val caption: String

    data class Mapping(
        override val caption: String,
        val left: List<String>,
        val right: List<String>,
        val links: List<Pair<Int, Int>>
    ) : TeachingVisual

    data class Polynomial(
        override val caption: String,
        val coefficients: List<Double>,
        val xMin: Double,
        val xMax: Double,
        val yMin: Double,
        val yMax: Double,
        val tangentX: Double? = null
    ) : TeachingVisual {
        fun value(x: Double): Double = coefficients.asReversed().fold(0.0) { sum, coefficient -> sum * x + coefficient }
        fun slope(x: Double): Double = coefficients.indices.drop(1).reversed().fold(0.0) { sum, degree ->
            sum * x + degree * coefficients[degree]
        }
    }

    data class CoordinatePlane(
        override val caption: String,
        val xMin: Double,
        val xMax: Double,
        val yMin: Double,
        val yMax: Double,
        val curves: List<GraphCurve>,
        val points: List<GraphPoint>,
        val segments: List<GraphSegment>,
        val intervals: List<Pair<Double, Double>>
    ) : TeachingVisual
}

data class GraphCurve(val coefficients: List<Double>) {
    fun value(x: Double): Double = coefficients.asReversed().fold(0.0) { sum, coefficient -> sum * x + coefficient }
}
data class GraphPoint(val x: Double, val y: Double, val label: String)
data class GraphSegment(val x1: Double, val y1: Double, val x2: Double, val y2: Double)

internal object TeachingVisualCodec {
    const val schema = """如图能帮助理解，在当前对象增加可选 visual 字段，否则为 null。只支持映射图、多项式图和受限坐标板书。映射图为 {"kind":"mapping","caption":"说明图中具体关系和观察重点","left":["1","2","3"],"right":["a","b"],"links":[[0,0],[1,1],[2,0]]}，每侧1至6个元素。多项式图为 {"kind":"polynomial","caption":"说明曲线及观察重点","coefficients":[0,0,1],"xMin":-3,"xMax":3,"yMin":-1,"yMax":9,"tangentX":1}，coefficients 按常数项到最高次排列，最多5次。坐标板书为 {"kind":"coordinate","caption":"说明当前图示要观察的关系","xMin":-3,"xMax":3,"yMin":-2,"yMax":8,"curves":[[0,0,1]],"points":[{"x":1,"y":1,"label":"A"}],"segments":[{"x1":0,"y1":0,"x2":1,"y2":1}],"intervals":[[-1,1]]}。曲线是多项式系数数组，最多4条、每条最多6个系数；点最多8个；线段最多8条；区间最多3个且只标记横轴范围。所有坐标必须在边界内。必须先在文字里说明图表示的例子或函数，确保参数一致。正式检验只展示题目已给条件，图示不得泄露解题结果或正确选项。不要输出 HTML、SVG、图片链接、绘图代码或图片搜索占位符。"""

    fun decode(json: JSONObject?): TeachingVisual? = runCatching {
        if (json == null) return null
        val caption = json.getString("caption").trim()
        require(caption.length in 1..240)
        when (json.getString("kind")) {
            "mapping" -> {
                fun labels(name: String): List<String> {
                    val array = json.getJSONArray(name)
                    require(array.length() in 1..6)
                    return List(array.length()) { array.getString(it).trim().also { value -> require(value.length in 1..16) } }
                }
                val left = labels("left")
                val right = labels("right")
                val edges = json.getJSONArray("links")
                require(edges.length() in 1..24)
                val links = List(edges.length()) { index ->
                    val edge = edges.getJSONArray(index)
                    require(edge.length() == 2)
                    val from = edge.getDouble(0)
                    val to = edge.getDouble(1)
                    require(from == from.toInt().toDouble() && to == to.toInt().toDouble())
                    require(from.toInt() in left.indices && to.toInt() in right.indices)
                    from.toInt() to to.toInt()
                }.distinct()
                TeachingVisual.Mapping(caption, left, right, links)
            }
            "polynomial" -> {
                val array = json.getJSONArray("coefficients")
                require(array.length() in 1..6)
                val coefficients = List(array.length()) { array.getDouble(it).also { value -> require(value.isFinite() && abs(value) <= 10000) } }
                val xMin = json.getDouble("xMin")
                val xMax = json.getDouble("xMax")
                val yMin = json.getDouble("yMin")
                val yMax = json.getDouble("yMax")
                require(listOf(xMin, xMax, yMin, yMax).all { it.isFinite() && abs(it) <= 10000 })
                require(xMax - xMin in 0.001..10000.0 && yMax - yMin in 0.001..10000.0)
                val tangent = if (json.has("tangentX") && !json.isNull("tangentX")) json.getDouble("tangentX") else null
                require(tangent == null || tangent.isFinite() && tangent in xMin..xMax)
                val plot = TeachingVisual.Polynomial(caption, coefficients, xMin, xMax, yMin, yMax, tangent)
                require(tangent == null || plot.value(tangent) in yMin..yMax)
                plot
            }
            "coordinate" -> {
                val xMin = json.getDouble("xMin"); val xMax = json.getDouble("xMax")
                val yMin = json.getDouble("yMin"); val yMax = json.getDouble("yMax")
                require(listOf(xMin, xMax, yMin, yMax).all { it.isFinite() && abs(it) <= 10000 })
                require(xMax - xMin in 0.001..10000.0 && yMax - yMin in 0.001..10000.0)
                fun inside(x: Double, y: Double) = x.isFinite() && y.isFinite() && x in xMin..xMax && y in yMin..yMax
                val curvesJson = json.getJSONArray("curves")
                require(curvesJson.length() in 1..4)
                val curves = List(curvesJson.length()) { index ->
                    val coefficientsJson = curvesJson.getJSONArray(index)
                    require(coefficientsJson.length() in 1..6)
                    GraphCurve(List(coefficientsJson.length()) { i -> coefficientsJson.getDouble(i).also { value ->
                        require(value.isFinite() && abs(value) <= 10000)
                    } })
                }
                val pointsJson = json.getJSONArray("points")
                require(pointsJson.length() <= 8)
                val points = List(pointsJson.length()) { index -> pointsJson.getJSONObject(index).let { point ->
                    val x = point.getDouble("x"); val y = point.getDouble("y"); val label = point.optString("label")
                    require(inside(x, y) && label.length <= 16)
                    GraphPoint(x, y, label)
                } }
                val segmentsJson = json.getJSONArray("segments")
                require(segmentsJson.length() <= 8)
                val segments = List(segmentsJson.length()) { index -> segmentsJson.getJSONObject(index).let { segment ->
                    val x1 = segment.getDouble("x1"); val y1 = segment.getDouble("y1")
                    val x2 = segment.getDouble("x2"); val y2 = segment.getDouble("y2")
                    require(inside(x1, y1) && inside(x2, y2))
                    GraphSegment(x1, y1, x2, y2)
                } }
                val intervalsJson = json.getJSONArray("intervals")
                require(intervalsJson.length() <= 3)
                val intervals = List(intervalsJson.length()) { index ->
                    val interval = intervalsJson.getJSONArray(index)
                    require(interval.length() == 2)
                    val from = interval.getDouble(0); val to = interval.getDouble(1)
                    require(from.isFinite() && to.isFinite() && from in xMin..xMax && to in xMin..xMax && from < to)
                    from to to
                }
                TeachingVisual.CoordinatePlane(caption, xMin, xMax, yMin, yMax, curves, points, segments, intervals)
            }
            else -> null
        }
    }.getOrNull()

    fun decodeValidated(json: JSONObject?): TeachingVisual? {
        if (json == null) return null
        return decode(json) ?: error("AI 返回的图示参数无效，请重试。")
    }

    fun encode(visual: TeachingVisual?): JSONObject? = when (visual) {
        null -> null
        is TeachingVisual.Mapping -> JSONObject().put("kind", "mapping").put("caption", visual.caption)
            .put("left", JSONArray(visual.left)).put("right", JSONArray(visual.right))
            .put("links", JSONArray(visual.links.map { JSONArray(listOf(it.first, it.second)) }))
        is TeachingVisual.Polynomial -> JSONObject().put("kind", "polynomial").put("caption", visual.caption)
            .put("coefficients", JSONArray(visual.coefficients)).put("xMin", visual.xMin).put("xMax", visual.xMax)
            .put("yMin", visual.yMin).put("yMax", visual.yMax).put("tangentX", visual.tangentX)
        is TeachingVisual.CoordinatePlane -> JSONObject().put("kind", "coordinate").put("caption", visual.caption)
            .put("xMin", visual.xMin).put("xMax", visual.xMax).put("yMin", visual.yMin).put("yMax", visual.yMax)
            .put("curves", JSONArray(visual.curves.map { JSONArray(it.coefficients) }))
            .put("points", JSONArray(visual.points.map { JSONObject().put("x", it.x).put("y", it.y).put("label", it.label) }))
            .put("segments", JSONArray(visual.segments.map { JSONObject().put("x1", it.x1).put("y1", it.y1).put("x2", it.x2).put("y2", it.y2) }))
            .put("intervals", JSONArray(visual.intervals.map { JSONArray(listOf(it.first, it.second)) }))
    }
}
