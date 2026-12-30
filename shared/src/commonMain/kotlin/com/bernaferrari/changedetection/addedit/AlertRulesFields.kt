package com.bernaferrari.changedetection.addedit

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bernaferrari.changedetection.detection.AlertCondition
import com.bernaferrari.changedetection.detection.AlertInput
import com.bernaferrari.changedetection.detection.AlertRules
import com.bernaferrari.changedetection.localization.stringResource
import com.bernaferrari.changedetection.shared.generated.resources.*
import com.bernaferrari.changedetection.ui.kit.ConnectedChoice

/** Conditions on the text of a change. They only filter notifications, and the description says so. */
@Composable
internal fun AlertRulesFields(rules: AlertRules, enabled: Boolean, onChange: (AlertRules) -> Unit) {
    fun replace(index: Int, condition: AlertCondition) = onChange(rules.copy(conditions = rules.conditions.mapIndexed { i, old -> if (i == index) condition else old }))
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.alert_rules_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(Res.string.alert_rules_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (rules.conditions.size > 1) {
            val any = stringResource(Res.string.alert_rules_any)
            val all = stringResource(Res.string.alert_rules_all)
            ConnectedChoice(
                options = listOf(false, true),
                selected = rules.matchAll,
                onSelect = { onChange(rules.copy(matchAll = it)) },
                modifier = Modifier,
                enabled = enabled,
            ) { if (it) all else any }
        }
        rules.conditions.forEachIndexed { index, condition ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MenuChoice(AlertInput.entries, condition.input, enabled, { replace(index, condition.copy(input = it)) }) { it.label() }
                    MenuChoice(listOf(true, false), condition.contains, enabled, { replace(index, condition.copy(contains = it)) }) {
                        stringResource(if (it) Res.string.alert_rule_contains else Res.string.alert_rule_not_contains)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = condition.phrase,
                        onValueChange = { replace(index, condition.copy(phrase = it)) },
                        label = { Text(stringResource(Res.string.alert_rule_phrase)) },
                        modifier = Modifier.weight(1f),
                        enabled = enabled,
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                    )
                    IconButton(enabled = enabled, onClick = { onChange(rules.copy(conditions = rules.conditions.filterIndexed { i, _ -> i != index })) }) {
                        Icon(Icons.Default.Close, stringResource(Res.string.alert_rules_remove))
                    }
                }
            }
        }
        TextButton(enabled = enabled, onClick = { onChange(rules.copy(conditions = rules.conditions + AlertCondition())) }, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text(stringResource(Res.string.alert_rules_add))
        }
    }
}

@Composable
private fun AlertInput.label(): String = stringResource(
    when (this) {
        AlertInput.CURRENT -> Res.string.alert_rule_current
        AlertInput.PREVIOUS -> Res.string.alert_rule_previous
        AlertInput.ADDED -> Res.string.alert_rule_added
        AlertInput.REMOVED -> Res.string.alert_rule_removed
    },
)

@Composable
private fun <T> MenuChoice(options: List<T>, selected: T, enabled: Boolean, onSelect: (T) -> Unit, label: @Composable (T) -> String) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled) {
            Text(label(selected))
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Rounded.ExpandMore, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(label(option)) }, onClick = {
                    expanded = false
                    onSelect(option)
                })
            }
        }
    }
}
