package com.idol.store.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.idol.store.R
import com.idol.store.data.SecurityResult
import com.idol.store.data.scannedTag

/**
 * The scanner UI intentionally presents a reliability percentage, not a SAFE/UNSAFE
 * verdict. The score is advisory and the user always chooses whether to continue.
 */
@Composable
fun SecurityGateSheet(vm: StoreViewModel) {
    val gate by vm.securityGate.collectAsState()
    val securityMap by vm.securityStates.collectAsState()
    val loading by vm.securityLoading.collectAsState()
    val request = gate ?: return
    val report: SecurityResult? = securityMap[request.app.id]?.takeIf { it.scannedTag == request.tag }
    val trustScore = report?.trustPercent?.coerceIn(1, 100)
    val coverage = report?.assessmentCoveragePercent?.coerceIn(0, 100)

    Dialog(onDismissRequest = { vm.cancelGate() }) {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.HelpOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.security_gate_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 17.sp,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.security_gate_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (loading) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.security_scanning))
                        }
                        Text(
                            stringResource(R.string.security_scanning_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (report != null && trustScore != null) {
                        Text(
                            stringResource(R.string.sec_trust_percent_fmt, trustScore),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        coverage?.let { value ->
                            Text(
                                stringResource(R.string.sec_coverage_percent_fmt, value),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        report.scannedTag?.let {
                            Text(
                                stringResource(R.string.sec_scanned_version_fmt, it),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Text(
                            stringResource(R.string.sec_status_not_scanned),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(R.string.sec_status_not_scanned_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                when {
                    loading -> {
                        OutlinedButton(
                            onClick = { vm.cancelGate() },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.sec_cancel_btn)) }
                    }
                    trustScore == null -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { vm.confirmGateDownload() },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.sec_confirm_unscanned_btn)) }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = { vm.refreshSecurityReport() },
                                    modifier = Modifier.weight(1f),
                                ) { Text(stringResource(R.string.sec_retry_report_btn)) }
                                OutlinedButton(
                                    onClick = { vm.cancelGate() },
                                    modifier = Modifier.weight(1f),
                                ) { Text(stringResource(R.string.sec_cancel_btn)) }
                            }
                        }
                    }
                    else -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { vm.confirmGateDownload() },
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.sec_confirm_assessed_btn)) }
                            OutlinedButton(
                                onClick = { vm.cancelGate() },
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.sec_cancel_btn)) }
                        }
                    }
                }
            }
        }
    }
}

/** Release detail page: show the trust percentage without a qualitative verdict. */
@Composable
@Suppress("UNUSED_PARAMETER")
fun SecurityStatusCard(vm: StoreViewModel, appId: String, tag: String, assetName: String) {
    val securityMap by vm.securityStates.collectAsState()
    val loading by vm.securityLoading.collectAsState()
    val report = securityMap[appId]?.takeIf { it.scannedTag == tag }
    val trustScore = report?.trustPercent?.coerceIn(1, 100)
    val coverage = report?.assessmentCoveragePercent?.coerceIn(0, 100)

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                Icons.Filled.HelpOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column {
            when {
                loading -> Text(
                    stringResource(R.string.security_scanning),
                    style = MaterialTheme.typography.titleSmall,
                )
                trustScore != null -> {
                    Text(
                        stringResource(R.string.sec_trust_percent_fmt, trustScore),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    coverage?.let { value ->
                        Text(
                            stringResource(R.string.sec_coverage_percent_fmt, value),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    Text(
                        stringResource(R.string.sec_status_not_scanned),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        stringResource(R.string.sec_status_not_scanned_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
