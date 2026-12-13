package moe.rukamori.archivetune.ui.player.player_0.sett

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.SleepTimerFadeOutKey
import moe.rukamori.archivetune.playback.host.AdvancedSleepTimer
import moe.rukamori.archivetune.ui.main.LocalPlayerConnection
import moe.rukamori.archivetune.ui.player.player_0.buttons.PlayerAction
import moe.rukamori.archivetune.ui.settings.SettingsDimensions
import moe.rukamori.archivetune.ui.state.PlayerUiState
import moe.rukamori.archivetune.ui.theme.LocalArchiveTuneFontFamily
import moe.rukamori.archivetune.ui.theme.LocalYumaColors
import moe.rukamori.archivetune.ui.theme.yumaCombinedClickable
import moe.rukamori.archivetune.ui.theme.yumaGlassCard
import moe.rukamori.archivetune.utils.rememberPreference

@Composable
fun SleepTimerMenuContent(
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    onBackClick: () -> Unit
) {
    val playerConnection = LocalPlayerConnection.current
    val pauseAtTrackEnd =
        playerConnection?.service?.sleepTimer?.pauseWhenSongEnd?.collectAsStateWithLifecycle()?.value == true
    val pauseAtQueueEnd =
        playerConnection?.service?.sleepTimer?.pauseAtQueueEnd?.collectAsStateWithLifecycle()?.value == true
    val (fadeOutEnabled, setFadeOutEnabled) = rememberPreference(SleepTimerFadeOutKey, defaultValue = true)

    val sleepTimerSecs = state.sleepTimerRemainingSeconds
    val isTimerActive = sleepTimerSecs != null || pauseAtTrackEnd || pauseAtQueueEnd

    var selectedMinutes by remember { mutableIntStateOf(15) }
    val displayMinutes = if (sleepTimerSecs != null) {
        (sleepTimerSecs + 59) / 60
    } else {
        selectedMinutes
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.sleep_timer_title),
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalArchiveTuneFontFamily.current,
            modifier = Modifier.padding(start = 4.dp, bottom = 20.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .yumaCombinedClickable {
                        if (sleepTimerSecs != null) {
                            onAction(PlayerAction.AdjustSleepTimer(-5))
                        } else {
                            if (selectedMinutes > 5) selectedMinutes -= 5
                        }
                    }
                    .yumaGlassCard(
                        shape = RoundedCornerShape(50),
                        backgroundColor = LocalYumaColors.current.glassBackground,
                        borderColor = LocalYumaColors.current.glassBorder,
                        strokeWidth = SettingsDimensions.GlassBorderThickness,
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text("-5", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = LocalArchiveTuneFontFamily.current)
            }

            Column(
                modifier = Modifier.width(140.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text =
                        when {
                            pauseAtTrackEnd -> "1 track"
                            pauseAtQueueEnd -> "Queue"
                            else -> "$displayMinutes"
                        },
                    color = Color.White,
                    fontSize = if (pauseAtTrackEnd || pauseAtQueueEnd) 26.sp else 36.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = LocalArchiveTuneFontFamily.current
                )
                Text(
                    text =
                        when {
                            pauseAtTrackEnd -> "Stop at end of track"
                            pauseAtQueueEnd -> "Stop at end of queue"
                            else -> stringResource(R.string.minutes_unit)
                        },
                    color = Color.White.copy(alpha = SettingsDimensions.YumaRowSubtitleAlpha),
                    fontSize = 12.sp,
                    fontFamily = LocalArchiveTuneFontFamily.current
                )
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .yumaCombinedClickable {
                        if (sleepTimerSecs != null) {
                            onAction(PlayerAction.AdjustSleepTimer(5))
                        } else {
                            if (selectedMinutes < 120) selectedMinutes += 5
                        }
                    }
                    .yumaGlassCard(
                        shape = RoundedCornerShape(50),
                        backgroundColor = LocalYumaColors.current.glassBackground,
                        borderColor = LocalYumaColors.current.glassBorder,
                        strokeWidth = SettingsDimensions.GlassBorderThickness,
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text("+5", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = LocalArchiveTuneFontFamily.current)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .yumaCombinedClickable {
                        onAction(PlayerAction.StartSleepTimer(AdvancedSleepTimer.END_OF_TRACK))
                        onBackClick()
                    }
                    .yumaGlassCard(
                        shape = RoundedCornerShape(14.dp),
                        backgroundColor =
                            if (pauseAtTrackEnd) {
                                Color(state.vibrantColor).copy(alpha = 0.35f)
                            } else {
                                LocalYumaColors.current.glassBackground
                            },
                        borderColor = LocalYumaColors.current.glassBorder,
                        strokeWidth = SettingsDimensions.GlassBorderThickness,
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "End of track",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = LocalArchiveTuneFontFamily.current,
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .yumaCombinedClickable {
                        onAction(PlayerAction.StartSleepTimer(AdvancedSleepTimer.END_OF_QUEUE))
                        onBackClick()
                    }
                    .yumaGlassCard(
                        shape = RoundedCornerShape(14.dp),
                        backgroundColor =
                            if (pauseAtQueueEnd) {
                                Color(state.vibrantColor).copy(alpha = 0.35f)
                            } else {
                                LocalYumaColors.current.glassBackground
                            },
                        borderColor = LocalYumaColors.current.glassBorder,
                        strokeWidth = SettingsDimensions.GlassBorderThickness,
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "End of queue",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = LocalArchiveTuneFontFamily.current,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        SettingsSwitchRow(
            title = "Smooth fade-out",
            subtitle = "Gently lowers volume over the last 15 seconds before pausing",
            checked = fadeOutEnabled,
            onCheckedChange = setFadeOutEnabled,
            vibrantColor = Color(state.vibrantColor),
            index = 0,
            count = 1,
        )

        Spacer(modifier = Modifier.height(16.dp))

        val actionColor = if (isTimerActive) Color(0xFFB33A3A).copy(alpha = 0.8f) else Color(state.vibrantColor)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .yumaCombinedClickable {
                    if (isTimerActive) {
                        onAction(PlayerAction.StopSleepTimer)
                    } else {
                        onAction(PlayerAction.StartSleepTimer(selectedMinutes))
                    }
                    onBackClick()
                }
                .yumaGlassCard(
                    shape = RoundedCornerShape(16.dp),
                    backgroundColor = actionColor,
                    borderColor = Color.Transparent,
                    strokeWidth = SettingsDimensions.GlassBorderThickness,
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isTimerActive) stringResource(R.string.stop_timer) else stringResource(R.string.start_timer),
                color = if (isTimerActive) Color.White else (if (Color(state.vibrantColor).luminance() > 0.5f) Color.Black else Color.White),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalArchiveTuneFontFamily.current
            )
        }
    }
}
