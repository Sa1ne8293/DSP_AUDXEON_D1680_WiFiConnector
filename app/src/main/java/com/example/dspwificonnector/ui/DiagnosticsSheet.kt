package com.example.dspwificonnector.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dspwificonnector.DspUiState
import com.example.dspwificonnector.LogDirection
import com.example.dspwificonnector.ui.theme.AccentCyan
import com.example.dspwificonnector.ui.theme.DarkBackground
import com.example.dspwificonnector.ui.theme.DarkOutline
import com.example.dspwificonnector.ui.theme.DarkSurface
import com.example.dspwificonnector.ui.theme.DarkSurfaceVariant
import com.example.dspwificonnector.ui.theme.StatusAmber
import com.example.dspwificonnector.ui.theme.StatusGreen
import com.example.dspwificonnector.ui.theme.StatusRed
import com.example.dspwificonnector.ui.theme.TextPrimary
import com.example.dspwificonnector.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsModalSheet(
    state: DspUiState,
    onDismiss: () -> Unit,
    onToggleKeepAlive: (Boolean) -> Unit,
    onRefreshNetStatus: () -> Unit,
    onCopyLog: () -> Unit,
    onClearLog: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    LaunchedEffect(state.logs.size) {
        if (state.logs.isNotEmpty()) {
            listState.animateScrollToItem(state.logs.lastIndex)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DarkSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Diagnostics & Hex Log",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                TextButton(onClick = onDismiss) {
                    Text("Close", color = AccentCyan)
                }
            }

            // Network + DSP info summary (capped + scrollable for short landscape screens)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 165.dp)
                    .verticalScroll(rememberScrollState())
                    .clip(RoundedCornerShape(10.dp))
                    .background(DarkSurfaceVariant)
                    .border(1.dp, DarkOutline, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Wi-Fi Bound: ${if (state.isWifiBound) "Yes" else "No"}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.isWifiBound) StatusGreen else StatusRed
                    )
                    Text(
                        text = "DSP Online: ${if (state.isDspOnline) "Yes" else "No"}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.isDspOnline) StatusGreen else StatusRed
                    )
                }

                state.discoveryInfo?.let { info ->
                    Text(
                        text = "ProId=${info.proIdHex} Addr=${info.addrHex} • ${info.firmwareVersion} (${info.firmwareDate}) • SN=${info.devSn}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (state.isMobileInternetAvailable) StatusGreen else StatusAmber)
                        )
                        Text(
                            text = state.activeDefaultNetworkInfo,
                            fontSize = 11.sp,
                            color = if (state.isMobileInternetAvailable) StatusGreen else StatusAmber
                        )
                    }
                    TextButton(onClick = onRefreshNetStatus) {
                        Text("Check Net", fontSize = 11.sp, color = AccentCyan)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Idle 6s Keep-Alive (FunId=2)",
                        fontSize = 12.sp,
                        color = TextPrimary
                    )
                    Switch(
                        checked = state.isKeepAliveEnabled,
                        onCheckedChange = onToggleKeepAlive,
                        enabled = state.isWifiBound && state.discoveryInfo != null
                    )
                }
            }

            // Log Header + Copy / Clear
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "UDP Hex Log (${state.logs.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onClearLog) {
                        Text("Clear", color = TextSecondary, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onCopyLog,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, AccentCyan)
                    ) {
                        Text("Copy Log", color = AccentCyan, fontSize = 12.sp)
                    }
                }
            }

            HorizontalDivider(color = DarkOutline)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(DarkBackground)
                    .border(1.dp, DarkOutline, RoundedCornerShape(10.dp))
                    .padding(8.dp)
            ) {
                if (state.logs.isEmpty()) {
                    Text(
                        text = "No UDP packets logged yet.",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = TextSecondary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(items = state.logs, key = { it.id }) { entry ->
                            val color: Color = when (entry.direction) {
                                LogDirection.TX -> AccentCyan
                                LogDirection.RX -> StatusGreen
                                LogDirection.NET -> TextSecondary
                                LogDirection.ERR -> StatusRed
                            }
                            Text(
                                text = entry.formatLine(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = color,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                            )
                        }
                    }
                }
            }
        }
    }
}
