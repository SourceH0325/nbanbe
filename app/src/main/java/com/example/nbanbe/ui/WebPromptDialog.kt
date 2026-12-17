package com.example.nbanbe.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.nbanbe.engine.WebPromptRequest

private val PromptSurface = Color(0xFF14161D)
private val PromptInner = Color(0xFF1B1E28)
private val PromptBorder = Color(0xFF282D3D)
private val PromptAccent = Color(0xFF4DA6FF)
private val PromptMuted = Color(0xFF98A0B3)

@Composable
fun WebPromptDialog(prompt: WebPromptRequest) {
    when (prompt) {
        is WebPromptRequest.Choice -> ChoicePromptDialog(prompt)
        is WebPromptRequest.Alert -> AlertPromptDialog(prompt)
        is WebPromptRequest.Confirm -> ConfirmPromptDialog(prompt)
        is WebPromptRequest.TextInput -> TextInputPromptDialog(prompt)
    }
}

@Composable
private fun ChoicePromptDialog(prompt: WebPromptRequest.Choice) {
    var selectedIds by remember(prompt) {
        mutableStateOf(
            prompt.items
                .filter { it.selected && !it.isGroupHeader && !it.isSeparator && !it.disabled }
                .map { it.id }
                .toSet()
        )
    }

    AlertDialog(
        onDismissRequest = prompt.onDismiss,
        containerColor = PromptSurface,
        titleContentColor = Color.White,
        textContentColor = Color(0xFFE5E9F2),
        shape = RoundedCornerShape(20.dp),
        title = {
            val heading = prompt.title.ifBlank { prompt.message.ifBlank { "옵션 선택" } }
            Text(
                text = heading,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (prompt.title.isNotBlank() && prompt.message.isNotBlank()) {
                    Text(
                        text = prompt.message,
                        fontSize = 13.sp,
                        color = PromptMuted,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }

                prompt.items.forEach { option ->
                    when {
                        option.isSeparator -> {
                            HorizontalDivider(
                                color = PromptBorder,
                                thickness = 1.dp,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                        option.isGroupHeader -> {
                            Text(
                                text = option.label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PromptMuted,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp, start = 4.dp)
                            )
                        }
                        else -> {
                            val isSelected = selectedIds.contains(option.id)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) PromptInner else Color.Transparent)
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(
                                                1.dp,
                                                PromptAccent.copy(alpha = 0.45f),
                                                RoundedCornerShape(12.dp)
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable(enabled = !option.disabled) {
                                        if (prompt.isMultiple) {
                                            selectedIds = if (isSelected) {
                                                selectedIds - option.id
                                            } else {
                                                selectedIds + option.id
                                            }
                                        } else {
                                            prompt.onConfirmIds(listOf(option.id))
                                        }
                                    }
                                    .padding(
                                        start = if (option.indent) 16.dp else 8.dp,
                                        end = 12.dp,
                                        top = 6.dp,
                                        bottom = 6.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (prompt.isMultiple) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = null,
                                        enabled = !option.disabled,
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = PromptAccent,
                                            uncheckedColor = PromptMuted,
                                            checkmarkColor = Color.Black
                                        )
                                    )
                                } else {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = null,
                                        enabled = !option.disabled,
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = PromptAccent,
                                            unselectedColor = PromptMuted
                                        )
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = option.label,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = when {
                                        option.disabled -> Color(0xFF606778)
                                        isSelected -> Color.White
                                        else -> Color(0xFFE0E4EE)
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (prompt.isMultiple) {
                TextButton(onClick = { prompt.onConfirmIds(selectedIds.toList()) }) {
                    Text("확인", color = PromptAccent, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = prompt.onDismiss) {
                Text("닫기", color = PromptMuted)
            }
        }
    )
}

@Composable
private fun AlertPromptDialog(prompt: WebPromptRequest.Alert) {
    AlertDialog(
        onDismissRequest = prompt.onDismiss,
        containerColor = PromptSurface,
        titleContentColor = Color.White,
        textContentColor = Color(0xFFE5E9F2),
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                text = prompt.title.ifBlank { "알림" },
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        },
        text = {
            if (prompt.message.isNotBlank()) {
                Text(text = prompt.message, fontSize = 14.sp, color = Color(0xFFE0E4EE))
            }
        },
        confirmButton = {
            TextButton(onClick = prompt.onDismiss) {
                Text("확인", color = PromptAccent, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun ConfirmPromptDialog(prompt: WebPromptRequest.Confirm) {
    AlertDialog(
        onDismissRequest = prompt.onDismiss,
        containerColor = PromptSurface,
        titleContentColor = Color.White,
        textContentColor = Color(0xFFE5E9F2),
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                text = prompt.title.ifBlank { "확인" },
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        },
        text = {
            if (prompt.message.isNotBlank()) {
                Text(text = prompt.message, fontSize = 14.sp, color = Color(0xFFE0E4EE))
            }
        },
        confirmButton = {
            TextButton(onClick = { prompt.onConfirm(true) }) {
                Text("확인", color = PromptAccent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = { prompt.onConfirm(false) }) {
                Text("취소", color = PromptMuted)
            }
        }
    )
}

@Composable
private fun TextInputPromptDialog(prompt: WebPromptRequest.TextInput) {
    var inputValue by remember(prompt) { mutableStateOf(prompt.defaultValue) }

    AlertDialog(
        onDismissRequest = prompt.onDismiss,
        containerColor = PromptSurface,
        titleContentColor = Color.White,
        textContentColor = Color(0xFFE5E9F2),
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                text = prompt.title.ifBlank { "입력" },
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (prompt.message.isNotBlank()) {
                    Text(text = prompt.message, fontSize = 14.sp, color = Color(0xFFE0E4EE))
                    Spacer(modifier = Modifier.height(10.dp))
                }
                OutlinedTextField(
                    value = inputValue,
                    onValueChange = { inputValue = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PromptAccent,
                        unfocusedBorderColor = PromptBorder,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = PromptAccent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { prompt.onConfirm(inputValue) }) {
                Text("확인", color = PromptAccent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = prompt.onDismiss) {
                Text("취소", color = PromptMuted)
            }
        }
    )
}
