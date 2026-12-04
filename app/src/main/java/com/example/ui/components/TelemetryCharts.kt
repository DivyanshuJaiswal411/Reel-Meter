package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.TelemetryDateUtils
import com.example.data.local.effectiveInstagramMinutes
import com.example.data.local.effectiveReelCount
import com.example.ui.theme.Outline
import com.example.ui.theme.Primary
import com.example.ui.theme.PrimaryContainer
import com.example.ui.theme.ReelMeterTextStyles
import com.example.ui.theme.Secondary
import com.example.ui.theme.Surface
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.SurfaceContainerHighest
import com.example.ui.theme.Tertiary
import com.example.ui.theme.TertiaryContainer

@Composable
fun QuotaRingGauge(
    progress: Float,
    percentInt: Int,
    modifier: Modifier = Modifier
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "quota_ring"
    )

    Box(
        modifier = modifier
            .size(112.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Daily quota ${percentInt} percent used"
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 7.dp.toPx()
            val arcInset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            drawArc(
                color = SurfaceContainerHighest,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(arcInset, arcInset),
                size = arcSize,
                style = Stroke(width = strokePx)
            )
            drawArc(
                color = if (percentInt >= 100) Tertiary else Primary,
                startAngle = -90f,
                sweepAngle = 360f * animatedProgress,
                useCenter = false,
                topLeft = Offset(arcInset, arcInset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$percentInt%",
                style = ReelMeterTextStyles.HeadlineSm.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "QUOTA",
                style = ReelMeterTextStyles.LabelCaps,
                color = Outline
            )
        }
    }
}

@Composable
fun WeeklyPulseHistogram(
    weekly: List<DailyTelemetryEntity>,
    todayDateKey: String,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val maxMinutes = remember(weekly) {
        (weekly.maxOfOrNull { it.effectiveInstagramMinutes() } ?: 0).coerceAtLeast(60)
    }
    val emptyBarBrush = remember {
        Brush.verticalGradient(listOf(SurfaceContainerHighest.copy(alpha = 0.35f), SurfaceContainerHighest.copy(alpha = 0.2f)))
    }
    val todayBarBrush = remember {
        Brush.verticalGradient(listOf(Secondary, Primary))
    }
    val weekendPeakBrush = remember {
        Brush.verticalGradient(listOf(TertiaryContainer.copy(alpha = 0.95f), TertiaryContainer.copy(alpha = 0.45f)))
    }
    val weekendRegularBrush = remember {
        Brush.verticalGradient(listOf(TertiaryContainer.copy(alpha = 0.72f), TertiaryContainer.copy(alpha = 0.45f)))
    }
    val defaultBarBrush = remember {
        Brush.verticalGradient(listOf(SurfaceContainerHighest, SurfaceContainerHighest))
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 144.dp)
            .padding(top = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        weekly.forEachIndexed { index, item ->
            val minutesSpent = item.effectiveInstagramMinutes()
            val fraction = if (minutesSpent <= 0) 0.08f else (minutesSpent.toFloat() / maxMinutes.toFloat()).coerceIn(0.15f, 1f)
            val isToday = item.dateKey == todayDateKey
            val isPeakWeekend = TelemetryDateUtils.isWeekend(item.dateKey) && minutesSpent > 0
            val isSelected = index == selectedIndex

            val hours = minutesSpent / 60
            val mins = minutesSpent % 60
            val durationShort = "${hours}h ${mins.toString().padStart(2, '0')}"

            val barBrush = when {
                minutesSpent <= 0 -> emptyBarBrush
                isToday -> todayBarBrush
                isPeakWeekend -> if (index == weekly.lastIndex) weekendPeakBrush else weekendRegularBrush
                else -> defaultBarBrush
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(132.dp)
                    .clickable { onSelectIndex(index) }
                    .semantics(mergeDescendants = true) {
                        contentDescription = "${item.fullDayName}: $hours hours $mins minutes"
                        selected = isSelected
                        role = Role.Tab
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                if ((isToday || isPeakWeekend || isSelected) && minutesSpent > 0) {
                    Text(
                        text = durationShort,
                        style = ReelMeterTextStyles.LabelCaps.copy(fontSize = 9.sp, letterSpacing = 0.sp),
                        color = when {
                            isToday -> Primary
                            isPeakWeekend -> Tertiary
                            else -> Outline
                        },
                        maxLines = 1
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp, bottom = 4.dp)
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .fillMaxHeight(fraction * 0.76f)
                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                        .background(barBrush)
                )
                Text(
                    text = item.shortDay,
                    style = ReelMeterTextStyles.LabelCaps.copy(
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.SemiBold
                    ),
                    color = when {
                        isToday -> Primary
                        isPeakWeekend -> Tertiary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
fun VolumeVsDurationChart(
    weekly: List<DailyTelemetryEntity>,
    selectedDayIndex: Int,
    dailyCap: Int,
    onDaySelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val count = weekly.size.coerceAtLeast(1)
    val maxReels = remember(weekly, dailyCap) {
        maxOf(weekly.maxOfOrNull { it.effectiveReelCount() } ?: 0, dailyCap.coerceAtLeast(30)).toFloat()
    }
    val maxDurationMinutes = remember(weekly) {
        maxOf(weekly.maxOfOrNull { it.effectiveInstagramMinutes() } ?: 0, 60).toFloat()
    }
    val gridDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }
    val capDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f) }
    val emptyBrush = remember {
        Brush.verticalGradient(listOf(SurfaceContainerHighest.copy(alpha = 0.4f), SurfaceContainerHighest.copy(alpha = 0.2f)))
    }
    val selectedBrush = remember {
        Brush.verticalGradient(listOf(Primary, PrimaryContainer.copy(alpha = 0.5f)))
    }
    val defaultBrush = remember {
        Brush.verticalGradient(listOf(PrimaryContainer.copy(alpha = 0.92f), Color(0xFF4533A3).copy(alpha = 0.25f)))
    }
    val splinePath = remember { Path() }
    val areaPath = remember { Path() }

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp)
                .semantics {
                    contentDescription = "Volume versus duration chart covering ${weekly.size} day entries"
                }
                .pointerInput(weekly) {
                    detectTapGestures { offset ->
                        val slotWidth = size.width / count.toFloat()
                        val idx = (offset.x / slotWidth).toInt().coerceIn(0, count - 1)
                        onDaySelected(idx)
                    }
                }
        ) {
            val chartTop = 14.dp.toPx()
            val chartBottom = size.height - 22.dp.toPx()
            val chartHeight = (chartBottom - chartTop).coerceAtLeast(40f)
            val slotWidth = size.width / count.toFloat()
            val barWidth = (slotWidth * 0.42f).coerceAtMost(24.dp.toPx())

            // Horizontal grid lines
            listOf(0.15f, 0.45f, 0.72f).forEach { ratio ->
                val y = chartTop + chartHeight * ratio
                drawLine(
                    color = SurfaceContainerHighest,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = gridDashEffect
                )
            }
            // Baseline
            drawLine(
                color = SurfaceContainerHighest,
                start = Offset(0f, chartBottom),
                end = Offset(size.width, chartBottom),
                strokeWidth = 1.dp.toPx()
            )

            // Daily Cap threshold line
            val capY = chartBottom - (dailyCap / maxReels) * chartHeight
            drawLine(
                color = Tertiary,
                start = Offset(0f, capY),
                end = Offset(size.width, capY),
                strokeWidth = 1.3.dp.toPx(),
                pathEffect = capDashEffect
            )

            // Bars
            val linePoints = mutableListOf<Offset>()
            weekly.forEachIndexed { idx, day ->
                val centerX = slotWidth * idx + slotWidth / 2f
                val reels = day.effectiveReelCount()
                val minutes = day.effectiveInstagramMinutes()
                val barHeight = if (reels <= 0) 4.dp.toPx() else ((reels / maxReels) * chartHeight).coerceAtLeast(8f)
                val barTop = chartBottom - barHeight
                val isSelected = idx == selectedDayIndex

                val brush = when {
                    reels <= 0 -> emptyBrush
                    isSelected -> selectedBrush
                    else -> defaultBrush
                }

                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(centerX - barWidth / 2f, barTop),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )

                if (isSelected) {
                    drawRoundRect(
                        color = Primary.copy(alpha = 0.65f),
                        topLeft = Offset(centerX - barWidth / 2f - 2.dp.toPx(), barTop - 2.dp.toPx()),
                        size = Size(barWidth + 4.dp.toPx(), barHeight + 2.dp.toPx()),
                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }

                val durationRatio = if (minutes <= 0) 0f else (minutes / maxDurationMinutes).coerceIn(0.05f, 0.96f)
                val lineY = chartBottom - durationRatio * chartHeight
                linePoints.add(Offset(centerX, lineY))
            }

            // Smooth spline + area fill
            if (linePoints.size >= 2) {
                splinePath.reset()
                splinePath.moveTo(linePoints.first().x, linePoints.first().y)
                for (i in 0 until linePoints.lastIndex) {
                    val p0 = linePoints[i]
                    val p1 = linePoints[i + 1]
                    val controlX = (p0.x + p1.x) / 2f
                    splinePath.cubicTo(controlX, p0.y, controlX, p1.y, p1.x, p1.y)
                }
                areaPath.reset()
                areaPath.addPath(splinePath)
                areaPath.lineTo(linePoints.last().x, chartBottom)
                areaPath.lineTo(linePoints.first().x, chartBottom)
                areaPath.close()
                drawPath(
                    path = areaPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(Secondary.copy(alpha = 0.30f), Color.Transparent),
                        startY = chartTop,
                        endY = chartBottom
                    )
                )
                drawPath(
                    path = splinePath,
                    color = Secondary,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Node dots
            linePoints.forEachIndexed { idx, pt ->
                if (idx == selectedDayIndex) {
                    drawCircle(color = Surface, radius = 5.dp.toPx(), center = pt)
                    drawCircle(color = Primary, radius = 3.8.dp.toPx(), center = pt)
                } else {
                    drawCircle(color = Secondary, radius = 2.8.dp.toPx(), center = pt)
                }
            }
        }

        // Day labels row (adaptive spacing for 1d, 7d, 30d, and All Time)
        val labelStep = when {
            weekly.size <= 10 -> 1
            weekly.size <= 20 -> 3
            else -> (weekly.size / 6).coerceAtLeast(4)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            weekly.forEachIndexed { idx, day ->
                val isSelected = idx == selectedDayIndex
                val showLabel = weekly.size <= 10 ||
                    idx == 0 ||
                    idx == weekly.lastIndex ||
                    idx == selectedDayIndex ||
                    idx % labelStep == 0
                val labelText = if (weekly.size > 10 && showLabel) {
                    day.dateKey.takeLast(5) // MM-dd for multi-week windows
                } else if (showLabel) {
                    day.shortDay
                } else {
                    ""
                }
                if (showLabel) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onDaySelected(idx) }
                            .semantics {
                                contentDescription = "Select ${day.dateLabel}"
                                selected = isSelected
                                role = Role.Tab
                            }
                            .padding(horizontal = if (weekly.size > 10) 2.dp else 8.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = labelText,
                            style = ReelMeterTextStyles.LabelCaps.copy(
                                fontSize = if (weekly.size > 10) 9.sp else 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSelected) Primary else Outline,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SessionDistributionDonut(
    quickCount: Int,
    mediumCount: Int,
    deepCount: Int,
    modifier: Modifier = Modifier
) {
    val totalCount = (quickCount + mediumCount + deepCount).coerceAtLeast(0)
    val divisor = totalCount.coerceAtLeast(1)
    val quickSweep = (quickCount.toFloat() / divisor) * 360f
    val mediumSweep = (mediumCount.toFloat() / divisor) * 360f
    val deepSweep = (deepCount.toFloat() / divisor) * 360f

    Box(
        modifier = modifier
            .size(112.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = if (totalCount == 0) {
                    "Zero recorded Instagram sessions"
                } else {
                    "$totalCount recorded sessions: $quickCount quick, $mediumCount medium, $deepCount deep"
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 12.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            drawArc(
                color = SurfaceContainerHigh,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx)
            )
            if (totalCount > 0) {
                val gap = 6f
                var currentAngle = -90f
                listOf(
                    Secondary to quickSweep,
                    PrimaryContainer to mediumSweep,
                    Tertiary to deepSweep
                ).forEach { (color, sweep) ->
                    if (sweep > gap) {
                        drawArc(
                            color = color,
                            startAngle = currentAngle,
                            sweepAngle = sweep - gap,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    } else if (sweep > 0f) {
                        drawArc(
                            color = color,
                            startAngle = currentAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                    currentAngle += sweep
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = totalCount.toString(),
                style = ReelMeterTextStyles.HeadlineSm.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (totalCount == 1) "SESSION" else "SESSIONS",
                style = ReelMeterTextStyles.LabelCaps.copy(fontSize = 8.sp),
                color = Outline
            )
        }
    }
}
