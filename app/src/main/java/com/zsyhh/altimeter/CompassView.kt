package com.zsyhh.altimeter

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 自定义罗盘表盘视图。
 * 顶部固定的红色指针代表手机当前朝向，表盘根据方位角旋转，使 N 始终指向真正的北方。
 */
class CompassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** 方位角（度），0=北，顺时针增大 */
    var azimuth: Float = 0f
        set(value) {
            field = value
            invalidate()
        }

    /** GPS 速度方向角（已做磁偏角校正，相对磁北的度数）；null = 无 GPS 航向，不绘制 */
    var courseBearing: Float? = null
        set(value) {
            field = value
            invalidate()
        }

    private val dialPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.parseColor("#90A4AE")
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#607D8B")
    }
    private val northPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E53935")
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#263238")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val pointerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D32F2F")
        style = Paint.Style.FILL
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#37474F")
        style = Paint.Style.FILL
    }
    private val coursePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FB8C00")
        style = Paint.Style.FILL
    }
    private val courseLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FB8C00")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }

    private val cardinals = arrayOf("N", "E", "S", "W")

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // 取正方形尺寸
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val size = min(w, h)
        setMeasuredDimension(size, size)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy) - 16f

        // 外圈
        canvas.drawCircle(cx, cy, radius, dialPaint)

        // 旋转表盘：azimuth 增大（手机顺时针转），表盘逆时针转，N 仍指向真北
        canvas.save()
        canvas.rotate(-azimuth, cx, cy)

        labelPaint.textSize = radius * 0.18f
        val labelRadius = radius * 0.72f

        for (deg in 0 until 360 step 15) {
            val angleRad = Math.toRadians((deg - 90).toDouble())
            val isMajor = deg % 45 == 0
            val outer = radius
            val inner = if (isMajor) radius * 0.82f else radius * 0.9f
            tickPaint.strokeWidth = if (isMajor) 6f else 3f

            val sx = cx + outer * cos(angleRad).toFloat()
            val sy = cy + outer * sin(angleRad).toFloat()
            val ex = cx + inner * cos(angleRad).toFloat()
            val ey = cy + inner * sin(angleRad).toFloat()
            canvas.drawLine(sx, sy, ex, ey, tickPaint)
        }

        // 四个基本方向字母（每 90°）
        for (i in cardinals.indices) {
            val deg = i * 90
            val angleRad = Math.toRadians((deg - 90).toDouble())
            val lx = cx + labelRadius * cos(angleRad).toFloat()
            val ly = cy + labelRadius * sin(angleRad).toFloat()
            // 让文字垂直居中
            val yOffset = (labelPaint.descent() + labelPaint.ascent()) / 2f
            labelPaint.color = if (i == 0) Color.parseColor("#E53935") else Color.parseColor("#263238")
            canvas.drawText(cardinals[i], lx, ly - yOffset, labelPaint)
        }

        // 表盘上的北向小三角
        val triPath = Path().apply {
            moveTo(cx, cy - radius * 0.82f)
            lineTo(cx - radius * 0.06f, cy - radius * 0.7f)
            lineTo(cx + radius * 0.06f, cy - radius * 0.7f)
            close()
        }
        canvas.drawPath(triPath, northPaint)

        // GPS 速度方向角箭头（橙色，随盘面旋转，指向行进方向）
        courseBearing?.let { cb ->
            val ang = Math.toRadians((cb - 90).toDouble())
            val tipR = radius * 0.95f
            val tipX = cx + tipR * cos(ang).toFloat()
            val tipY = cy + tipR * sin(ang).toFloat()
            canvas.drawLine(cx, cy, tipX, tipY, courseLinePaint)
            val baseR = radius * 0.80f
            val spread = Math.toRadians(8.0)
            val arrow = Path().apply {
                moveTo(tipX, tipY)
                lineTo(
                    cx + baseR * cos(ang - spread).toFloat(),
                    cy + baseR * sin(ang - spread).toFloat()
                )
                lineTo(
                    cx + baseR * cos(ang + spread).toFloat(),
                    cy + baseR * sin(ang + spread).toFloat()
                )
                close()
            }
            canvas.drawPath(arrow, coursePaint)
        }

        canvas.restore()

        // 顶部固定指针（手机朝向）
        val pointer = Path().apply {
            moveTo(cx, cy - radius - 2f)
            lineTo(cx - radius * 0.07f, cy - radius * 0.86f)
            lineTo(cx + radius * 0.07f, cy - radius * 0.86f)
            close()
        }
        canvas.drawPath(pointer, pointerPaint)

        // 中心点
        canvas.drawCircle(cx, cy, radius * 0.04f, centerPaint)
    }
}
