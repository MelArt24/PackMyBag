package com.am24.packmybag.presentation

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults.textButtonColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.am24.packmybag.R
import com.am24.packmybag.presentation.elements.DollarLoadingIndicator
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.darkGreen
import com.am24.packmybag.ui.theme.lightBlue
import com.am24.packmybag.ui.theme.lightGreen

@Composable
fun ChooseSumToInvestScreen(
    modifier: Modifier = Modifier,
    submitting: Boolean = false,
    error: String? = null,
    onSubmit: (String) -> Unit = {},
    onOpenProfile: (() -> Unit)? = null,
) {
    var showEnterYourSum by rememberSaveable { mutableStateOf(false) }

    if (showEnterYourSum) {
        EnterYourSum(
            onDismiss = { showEnterYourSum = false },
            submitting = submitting,
            error = error,
            onSubmit = onSubmit,
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ChooseSumToInvestText()
            Spacer(modifier = Modifier.height(32.dp))
            AmountButton(number = 100, enabled = !submitting, onClick = { onSubmit("100") })
            Spacer(modifier = Modifier.height(16.dp))
            AmountButton(number = 500, enabled = !submitting, onClick = { onSubmit("500") })
            Spacer(modifier = Modifier.height(16.dp))
            AmountButton(number = 1000, enabled = !submitting, onClick = { onSubmit("1000") })
            Spacer(modifier = Modifier.height(16.dp))
            AmountButton(number = 10000, enabled = !submitting, onClick = { onSubmit("10000") })
            Spacer(modifier = Modifier.height(16.dp))
            MyOwnAmountButton(onClick = { showEnterYourSum = true }, enabled = !submitting)
            if (!showEnterYourSum && error != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(error, color = MaterialTheme.colorScheme.error)
            }
        }
        if (onOpenProfile != null) {
            TextButton(onClick = onOpenProfile, enabled = !submitting) {
                Text(stringResource(R.string.navigation_profile))
            }
        }
        Text(
            text = stringResource(R.string.app_name),
            fontFamily = CodaFontFamily,
            fontSize = 22.sp,
            color = lightBlue
        )
    }

    if (submitting) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            DollarLoadingIndicator()
        }
    }
}

@Composable
fun ChooseSumToInvestText() {
    Text(
        text = "Choose amount to invest",
        fontSize = 30.sp,
        fontWeight = FontWeight.Normal,
        fontFamily = CodaFontFamily,
    )
}

@Composable
fun AmountButton(
    modifier: Modifier = Modifier,
    number: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)

    val transition = rememberInfiniteTransition(label = "buttonGradient")

    val startColor by transition.animateColor(
        initialValue = Color(0xFF102D69),
        targetValue = lightBlue,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "startColor"
    )

    val endColor by transition.animateColor(
        initialValue = lightBlue,
        targetValue = Color(0xFF102D69),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "endColor"
    )

    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .widthIn(max = 320.dp)
            .fillMaxWidth()
            .height(56.dp)
            .shadow(elevation = 6.dp, shape = shape)
            .background(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        startColor,
                        Color(0xFF1267C4),
                        endColor
                    )
                ),
                shape = shape
            ),
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color.White
        ),
        elevation = null
    ) {
        Text(
            text = "$ $number",
            fontFamily = CodaFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 18.sp
        )
    }
}

@Composable
fun MyOwnAmountButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean,
) {
    val shape = RoundedCornerShape(16.dp)

    val transition = rememberInfiniteTransition(label = "buttonGradient")

    val startColor by transition.animateColor(
        initialValue = darkGreen,
        targetValue = lightGreen,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "startColor"
    )

    val endColor by transition.animateColor(
        initialValue = lightGreen,
        targetValue = darkGreen,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "endColor"
    )

    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .widthIn(max = 320.dp)
            .fillMaxWidth()
            .height(56.dp)
            .shadow(elevation = 6.dp, shape = shape)
            .background(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        startColor,
                        darkGreen,
                        //Color(0xFF009305),
                        endColor
                    )
                ),
                shape = shape
            ),
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color.White
        ),
        elevation = null
    ) {
        Text(
            text = "My own amount",
            fontFamily = CodaFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 18.sp
        )
    }
}

@Composable
fun EnterYourSum(
    onDismiss: () -> Unit,
    submitting: Boolean = false,
    error: String? = null,
    onSubmit: (String) -> Unit = {},
) {
    val state = rememberTextFieldState()

    Dialog(onDismissRequest = { if (!submitting) onDismiss() }) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = Color(0xFF1267C4),
                contentColor = Color.White
            )
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Enter your sum",
                    fontFamily = CodaFontFamily,
                    fontSize = 24.sp
                )
                Text(
                    text = stringResource(R.string.simulation_amount_help),
                    fontSize = 14.sp
                )
                OutlinedTextField(
                    state = state,
                    enabled = !submitting,
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Amount") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.6f),
                        focusedLabelColor = Color.White,
                        unfocusedLabelColor = Color.White,
                        cursorColor = Color.White
                    )
                )
                if (error != null) {
                    Text(error)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !submitting,
                        colors = textButtonColors(contentColor = Color.White)
                    ) {
                        Text("Cancel")
                    }
                    TextButton(
                        onClick = { onSubmit(state.text.toString()) },
                        enabled = !submitting,
                        colors = textButtonColors(contentColor = Color.White)
                    ) {
                        Text("Save")
                    }
                }
            }
        }
    }
}

@Preview
@Composable
fun Preview() {
    ChooseSumToInvestScreen()
}

@Preview
@Composable
fun Preview2() {
    EnterYourSum({})
}
