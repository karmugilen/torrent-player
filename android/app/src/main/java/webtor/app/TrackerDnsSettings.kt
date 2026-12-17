package webtor.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

enum class TrackerDnsMode(val id: String, val label: String, val needsCustom: Boolean = false) {
    System("system", "System DNS"),
    Cloudflare("cloudflare", "Cloudflare · DoH"),
    Google("google", "Google · DoH"),
    Quad9("quad9", "Quad9 · DoH"),
    AdGuard("adguard", "AdGuard · DoH"),
    CustomDns("custom-dns", "Custom DNS · IP address", true),
    CustomDoh("custom-doh", "Custom DNS-over-HTTPS", true);

    companion object {
        fun parse(id: String?): TrackerDnsMode = entries.firstOrNull { it.id == id } ?: System
    }
}

@Composable
internal fun TrackerDnsSettingsContent(
    state: UiState,
    onApply: (TrackerDnsMode, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var mode by remember(state.dnsMode) { mutableStateOf(state.dnsMode) }
    var custom by remember(state.dnsCustom) { mutableStateOf(state.dnsCustom) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.dns_intro),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.selectableGroup()) {
            TrackerDnsMode.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusRing(shape = MaterialTheme.shapes.small, scaleOnFocus = 1.0f)
                        .selectable(
                            selected = mode == option,
                            role = Role.RadioButton,
                            onClick = { mode = option },
                        )
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = mode == option, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Text(option.displayLabel(), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        if (mode.needsCustom) {
            OutlinedTextField(
                value = custom,
                onValueChange = { custom = it },
                singleLine = true,
                label = {
                    Text(
                        if (mode == TrackerDnsMode.CustomDoh) stringResource(R.string.dns_doh_label)
                        else stringResource(R.string.dns_ip_label)
                    )
                },
                placeholder = {
                    Text(
                        if (mode == TrackerDnsMode.CustomDoh) stringResource(R.string.dns_doh_placeholder)
                        else stringResource(R.string.dns_ip_placeholder)
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Button(
            onClick = { onApply(mode, custom) },
            enabled = state.engineReady && (!mode.needsCustom || custom.isNotBlank()),
            modifier = Modifier
                .fillMaxWidth()
                .tvFocusRing(scaleOnFocus = 1.0f),
        ) {
            Text(stringResource(R.string.dns_apply))
        }
        val statusText = when {
            state.dnsError != null -> state.dnsError
            state.dnsApplied -> stringResource(R.string.dns_active, state.dnsMode.displayLabel())
            else -> stringResource(R.string.dns_waiting)
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.bodySmall,
            color = if (state.dnsError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
