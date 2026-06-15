package com.zsyhh.altimeter

/**
 * 用滑动时间窗内的最小二乘线性回归斜率来估计变化率（本工程用于垂直速度）。
 *
 * 相比“相邻两点差分”，回归斜率对噪声鲁棒得多：窗口内 N 个样本一起拟合直线，
 * 单个抖动点的影响被大幅摊薄，输出平滑且时延可控（≈窗口长度的一半）。
 * 这是变速表 / 变升率表（vario）的标准做法。
 *
 * @param windowSeconds 回归窗口长度（秒）；越大越平滑、时延越大。
 * @param outputAlpha   对回归结果再叠一层轻度 EMA（0~1，越小越平滑）；取 1 表示不额外平滑。
 */
class RateEstimator(
    private val windowSeconds: Double,
    private val outputAlpha: Float = 1f
) {
    private val times = ArrayDeque<Double>()   // 单调递增，单位秒
    private val values = ArrayDeque<Double>()
    private var smoothed = Float.NaN

    // 预热所需的最小时间跨度：窗口越大也最多只等 [MAX_WARMUP_SECONDS]；小窗口则等满整窗。
    // 没积够跨度就出值，斜率方差极大（开头几秒会算出几米每秒的假速率）。
    private val warmupSeconds = minOf(windowSeconds, MAX_WARMUP_SECONDS)

    /**
     * 加入一个样本并返回当前变化率估计（单位：value 单位 / 秒）。
     * 窗口内样本数 < [MIN_SAMPLES] 或时间跨度 < 预热门槛时返回 [Float.NaN]
     * （调用方据此决定是否更新显示，避免开头几秒的假值）。
     */
    fun update(timeSeconds: Double, value: Double): Float {
        times.addLast(timeSeconds)
        values.addLast(value)
        // 丢弃窗口外的旧样本（至少保留最新 1 个；长时间中断后自然只剩新点→返回 NaN 重新积累，
        // 不会用跨越间断的两点凑出一个假斜率）。
        val cutoff = timeSeconds - windowSeconds
        while (times.size > 1 && times.first() < cutoff) {
            times.removeFirst()
            values.removeFirst()
        }
        val n = times.size
        // 预热门槛：样本太少（两三点的拟合零残差、最抖）或时间跨度太短时不出值，
        // 待窗口积累到足够跨度再给值；长时间中断被裁回少量样本时也会重新预热。
        if (n < MIN_SAMPLES) return Float.NaN
        if (times.last() - times.first() < warmupSeconds) return Float.NaN

        var meanT = 0.0
        var meanY = 0.0
        for (i in 0 until n) {
            meanT += times[i]
            meanY += values[i]
        }
        meanT /= n
        meanY /= n
        var sxy = 0.0
        var sxx = 0.0
        for (i in 0 until n) {
            val dt = times[i] - meanT
            sxy += dt * (values[i] - meanY)
            sxx += dt * dt
        }
        if (sxx < 1e-9) return smoothed   // 时间几乎无跨度，无法求斜率
        val slope = (sxy / sxx).toFloat()

        smoothed = if (smoothed.isNaN() || outputAlpha >= 1f) {
            slope
        } else {
            smoothed + outputAlpha * (slope - smoothed)
        }
        return smoothed
    }

    fun reset() {
        times.clear()
        values.clear()
        smoothed = Float.NaN
    }

    companion object {
        /** 至少要 3 个样本才出值：两点拟合零残差、对噪声最敏感。 */
        private const val MIN_SAMPLES = 3

        /** 预热最长等待（秒）：大窗口也不必等满整窗，几秒跨度的斜率已足够可用。 */
        private const val MAX_WARMUP_SECONDS = 3.0
    }
}
