package app.resona.audio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.resona.AppSettings
import app.resona.R
import app.resona.core.player.ResonaPlaybackService
import app.resona.core.player.audio.EqualizerConfig
import kotlin.math.roundToInt

private data class BandSpec(val centerHz: Int, val minMb: Int, val maxMb: Int)

private val FALLBACK_BANDS = listOf(60, 230, 910, 3600, 14000).map { BandSpec(it, -1500, 1500) }

/**
 * The graphical equalizer in Resona's dark soft-UI (neumorphic) style: every control is moulded out
 * of one panel colour, the band channels are carved in and their handles ride above them, and the
 * bass / surround dials are raised discs. Edits persist to [AppSettings] and are pushed to the live
 * audio pipeline immediately.
 */
@Composable
fun EqualizerScreen(settings: AppSettings, onClose: () -> Unit) {
    val effects = ResonaPlaybackService.audioEffects
    val bands = remember(effects) {
        effects?.bands()?.takeIf { it.isNotEmpty() }
            ?.map { BandSpec(it.centerFreqHz, it.minMb, it.maxMb) }
            ?: FALLBACK_BANDS
    }
    val presetNames = remember(effects) { effects?.presetNames().orEmpty() }
    val effectsUsable = effects?.supported == true

    var config by remember {
        mutableStateOf(
            settings.equalizerConfig().let {
                if (it.bandLevelsMb.size == bands.size) it else it.copy(bandLevelsMb = List(bands.size) { 0 })
            },
        )
    }

    fun push(next: EqualizerConfig) {
        config = next
        settings.saveEqualizerConfig(next)
        ResonaPlaybackService.applyEqualizer(next)
    }
    val onCloseNow = rememberUpdatedState(onClose)

    Box(Modifier.fillMaxSize().background(Neu.Surface)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .then(
                    if (app.resona.rememberIsTelevision()) Modifier.padding(app.resona.tv.TvSafeArea)
                    else Modifier.padding(horizontal = 22.dp).padding(top = 12.dp),
                ),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .neuRaised(corner = 22.dp, depth = 5.dp)
                        .pointerInput(Unit) { detectTapGestures { onCloseNow.value() } }
                        .dpadButton(RoundedCornerShape(22.dp)) { onCloseNow.value() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_close),
                        tint = Neu.TextBright,
                    )
                }
                Text(
                    stringResource(R.string.equalizer_title),
                    Modifier.weight(1f).padding(start = 14.dp),
                    color = Neu.TextBright,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                NeuSwitch(checked = config.enabled, onCheckedChange = { push(config.copy(enabled = it)) })
            }

            if (!effectsUsable) {
                Text(
                    stringResource(R.string.equalizer_unsupported),
                    fontSize = 12.sp,
                    color = Neu.TextMuted,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }

            Spacer(Modifier.height(18.dp))
            Text(
                stringResource(R.string.equalizer_preset).uppercase(),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Neu.TextMuted,
            )
            Spacer(Modifier.height(10.dp))
            PresetRail(
                current = config.preset,
                presets = presetNames,
                enabled = config.enabled,
                onSelect = { name ->
                    val levels = effects?.presetBandLevels(name)
                    push(
                        config.copy(
                            enabled = true,
                            preset = name,
                            bandLevelsMb = levels?.takeIf { it.size == bands.size } ?: config.bandLevelsMb,
                        ),
                    )
                },
            )

            val isTv = app.resona.rememberIsTelevision()
            val knobs: @Composable () -> Unit = {
                RotaryKnob(
                    label = stringResource(R.string.equalizer_bass_boost),
                    value = config.bassBoost / 1000f,
                    enabled = config.enabled,
                    onValueChange = { push(config.copy(bassBoost = (it * 1000).toInt(), preset = EqualizerConfig.CUSTOM)) },
                    dialSize = if (isTv) 96.dp else 118.dp,
                )
                RotaryKnob(
                    label = stringResource(R.string.equalizer_surround),
                    value = config.virtualizer / 1000f,
                    enabled = config.enabled,
                    onValueChange = { push(config.copy(virtualizer = (it * 1000).toInt(), preset = EqualizerConfig.CUSTOM)) },
                    dialSize = if (isTv) 96.dp else 118.dp,
                )
            }
            Spacer(Modifier.weight(if (isTv) 0.2f else 0.7f))
            // TV is short and wide: the dials sit beside the bands instead of below them.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .weight(1f)
                    .height(if (isTv) 280.dp else 300.dp)
                    .neuInset(corner = 28.dp, depth = 6.dp)
                    .padding(horizontal = 12.dp, vertical = 20.dp),
            ) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    bands.forEachIndexed { index, band ->
                        val levelMb = config.bandLevelsMb.getOrElse(index) { 0 }
                        BandColumn(
                            band = band,
                            levelMb = levelMb,
                            enabled = config.enabled,
                            onLevel = { mb -> push(config.withBand(index, mb, band.minMb, band.maxMb)) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }

            if (isTv) {
                Spacer(Modifier.width(36.dp))
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { knobs() }
            }
            }

            if (!isTv) {
                Spacer(Modifier.height(36.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) { knobs() }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun BandColumn(
    band: BandSpec,
    levelMb: Int,
    enabled: Boolean,
    onLevel: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            "%+d".format(levelMb / 100),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (levelMb == 0 || !enabled) Neu.TextMuted else Neu.Accent,
        )
        NeuVerticalSlider(
            fraction = ((levelMb - band.minMb).toFloat() / (band.maxMb - band.minMb)).coerceIn(0f, 1f),
            zeroFraction = ((0 - band.minMb).toFloat() / (band.maxMb - band.minMb)).coerceIn(0f, 1f),
            enabled = enabled,
            onFraction = { f -> onLevel((band.minMb + f * (band.maxMb - band.minMb)).roundToInt()) },
            modifier = Modifier.weight(1f),
        )
        Text(freqLabel(band.centerHz), fontSize = 11.sp, color = Neu.TextMuted)
    }
}

/** A carved vertical channel with an accent fill from the 0 dB mark and a raised handle above it. */
@Composable
private fun NeuVerticalSlider(
    fraction: Float,
    zeroFraction: Float,
    enabled: Boolean,
    onFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cb = rememberUpdatedState(onFraction)
    val current = rememberUpdatedState(fraction)
    Box(
        modifier.width(40.dp)
            // One press = 1/20 of the range (1.5 dB on a ±15 dB band).
            .dpadAdjustable(RoundedCornerShape(20.dp), enabled) { d -> cb.value((current.value + d * 0.05f).coerceIn(0f, 1f)) }
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            Modifier
                .width(40.dp)
                .fillMaxHeight()
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { o -> cb.value((1f - o.y / size.height).coerceIn(0f, 1f)) }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectDragGestures { change, _ ->
                        change.consume()
                        cb.value((1f - change.position.y / size.height).coerceIn(0f, 1f))
                    }
                },
        ) {
            val cx = size.width / 2
            val channelW = 12.dp.toPx()
            val handleR = 12.dp.toPx()
            // Keep the handle fully inside the track ends.
            val travelTop = handleR
            val travelBottom = size.height - handleR
            fun yFor(f: Float) = travelBottom - (travelBottom - travelTop) * f
            // Carved channel.
            neuInsetRoundRect(
                Offset(cx - channelW / 2, 0f),
                Size(channelW, size.height),
                channelW / 2,
                4.5.dp.toPx(),
            )
            val zeroY = yFor(zeroFraction)
            val thumbY = yFor(fraction)
            // 0 dB tick.
            drawLine(Neu.TextMuted.copy(alpha = 0.55f), Offset(cx - 7.dp.toPx(), zeroY), Offset(cx + 7.dp.toPx(), zeroY), 1.5.dp.toPx())
            // Accent fill between 0 dB and the handle.
            drawLine(
                if (enabled) Neu.Accent else Neu.TextMuted,
                Offset(cx, zeroY),
                Offset(cx, thumbY),
                5.dp.toPx(),
                StrokeCap.Round,
            )
            // Raised handle floating above the channel.
            neuRaisedCircle(Offset(cx, thumbY), handleR, depth = 2.5.dp.toPx())
            drawCircle(Neu.Highlight, handleR, Offset(cx, thumbY), style = Stroke(1.dp.toPx()))
            drawCircle(if (enabled) Neu.Accent else Neu.TextMuted.copy(alpha = 0.6f), 3.5.dp.toPx(), Offset(cx, thumbY))
        }
    }
}

@Composable
private fun PresetRail(
    current: String,
    presets: List<String>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    val options = remember(presets) { (presets + EqualizerConfig.CUSTOM).distinct() }
    val listState = rememberLazyListState()
    val onSelectNow = rememberUpdatedState(onSelect)
    LaunchedEffect(current, options) {
        options.indexOf(current).takeIf { it >= 0 }?.let { listState.animateScrollToItem(it) }
    }
    LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(options, key = { it }) { name ->
            val selected = name == current
            val chipEnabled = enabled || name == EqualizerConfig.CUSTOM
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .then(
                        if (selected) Modifier.neuInset(corner = 20.dp, depth = 3.dp, fill = Neu.Groove)
                        else Modifier.neuRaised(corner = 20.dp, depth = 4.dp),
                    )
                    .pointerInput(chipEnabled) {
                        if (chipEnabled) detectTapGestures { onSelectNow.value(name) }
                    }
                    .dpadButton(RoundedCornerShape(50), enabled = chipEnabled) { onSelectNow.value(name) }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(
                    name,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        selected && chipEnabled -> Neu.Accent
                        chipEnabled -> Neu.TextBright
                        else -> Neu.TextMuted
                    },
                )
            }
        }
    }
}

/** Soft-UI toggle: a carved track with a raised knob that slides and picks up the accent when on. */
@Composable
private fun NeuSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val checkedNow = rememberUpdatedState(checked)
    val callback = rememberUpdatedState(onCheckedChange)
    Box(
        Modifier
            .size(width = 58.dp, height = 34.dp)
            .neuInset(corner = 17.dp, depth = 3.dp, fill = Neu.Groove)
            .pointerInput(Unit) { detectTapGestures { callback.value(!checkedNow.value) } }
            .dpadButton(RoundedCornerShape(17.dp)) { callback.value(!checkedNow.value) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = 12.dp.toPx()
            val cy = size.height / 2
            val cx = if (checked) size.width - r - 4.dp.toPx() else r + 4.dp.toPx()
            if (checked) {
                drawRoundRect(
                    Neu.Accent.copy(alpha = 0.28f),
                    topLeft = Offset(3.dp.toPx(), 3.dp.toPx()),
                    size = Size(size.width - 6.dp.toPx(), size.height - 6.dp.toPx()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()),
                )
            }
            neuRaisedCircle(Offset(cx, cy), r, depth = 3.5.dp.toPx())
            if (checked) drawCircle(Neu.Accent, 4.dp.toPx(), Offset(cx, cy))
        }
    }
}

private fun freqLabel(hz: Int): String = when {
    hz >= 1000 && hz % 1000 == 0 -> "${hz / 1000}k"
    hz >= 1000 -> "%.1fk".format(hz / 1000f)
    else -> hz.toString()
}
