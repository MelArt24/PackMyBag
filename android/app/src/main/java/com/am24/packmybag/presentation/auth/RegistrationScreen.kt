package com.am24.packmybag.presentation.auth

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.presentation.AuthFeedback
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.lightBlue

@Composable
internal fun RegistrationScreen(
    authState: AuthUiState,
    modifier: Modifier = Modifier,
    onSignUp: (String, String, String) -> Unit,
    onNavigateToSignInScreen: () -> Unit,
) {
    val nickname = rememberTextFieldState()
    val email = rememberTextFieldState()
    val password = remember { TextFieldState() }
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
            SignUpText()
            Spacer(modifier = Modifier.height(12.dp))
            RegistrationNicknameField(nickname)
            Spacer(modifier = Modifier.height(12.dp))
            RegistrationEmailField(email)
            Spacer(modifier = Modifier.height(12.dp))
            RegistrationPasswordField(password)
            Spacer(modifier = Modifier.height(16.dp))
            SignUpButton(
                onClick = {
                    onSignUp(
                        nickname.text.toString(),
                        email.text.toString(),
                        password.text.toString()
                    )
                },
                enabled = !authState.busy,
            )
            AuthFeedback(authState)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.yes_account),
                style = MaterialTheme.typography.bodyMedium
            )
            TextButton(
                onClick = onNavigateToSignInScreen,
                enabled = !authState.busy
            ) {
                Text(
                    text = stringResource(R.string.sign_in),
                    color = lightBlue
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.app_name),
            fontFamily = CodaFontFamily,
            fontSize = 22.sp,
            color = lightBlue
        )
    }
}

@Composable
fun SignUpText() {
    Text(
        text = "Sign Up",
        fontSize = 32.sp,
        fontWeight = FontWeight.Normal,
        fontFamily = CodaFontFamily,
    )
}

@Composable
private fun RegistrationNicknameField(state: TextFieldState) {

    OutlinedTextField(
        state = state,
        modifier = Modifier
            .widthIn(max = 320.dp)
            .fillMaxWidth(),
        label = { Text("Nickname") },
        shape = RoundedCornerShape(16.dp),
        textStyle = TextStyle(
            color = lightBlue,
            fontWeight = FontWeight.Bold
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = lightBlue,
            unfocusedBorderColor = if (state.text.isEmpty()) Color.Gray else lightBlue,
            focusedLabelColor = lightBlue,
            cursorColor = lightBlue
        )
    )

}

@Composable
private fun RegistrationEmailField(state: TextFieldState) {

    OutlinedTextField(
        state = state,
        modifier = Modifier
            .widthIn(max = 320.dp)
            .fillMaxWidth(),
        label = { Text("Email") },
        shape = RoundedCornerShape(16.dp),
        textStyle = TextStyle(
            color = lightBlue,
            fontWeight = FontWeight.Bold
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = lightBlue,
            unfocusedBorderColor = if (state.text.isEmpty()) Color.Gray else lightBlue,
            focusedLabelColor = lightBlue,
            cursorColor = lightBlue
        )
    )
}

@Composable
private fun RegistrationPasswordField(state: TextFieldState) {
    var passwordVisible by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }

    OutlinedSecureTextField(
        state = state,
        modifier = Modifier
            .widthIn(max = 320.dp)
            .fillMaxWidth()
            .onFocusChanged { focusState ->
                isFocused = focusState.isFocused
            },
        label = { Text("Password") },
        shape = RoundedCornerShape(16.dp),
        textStyle = TextStyle(
            color = lightBlue,
            fontWeight = FontWeight.Bold
        ),
        textObfuscationMode = if (passwordVisible) {
            TextObfuscationMode.Visible
        } else {
            TextObfuscationMode.RevealLastTyped
        },
        trailingIcon = {
            IconButton(
                onClick = {
                    passwordVisible = !passwordVisible
                }
            ) {
                Icon(
                    painter = painterResource(
                        if (passwordVisible) R.drawable.ic_visibility
                        else R.drawable.ic_visibility_off
                    ),
                    contentDescription = stringResource(
                        if (passwordVisible) R.string.hide_password
                        else R.string.show_password
                    ),
                    tint = if (isFocused) lightBlue else LocalContentColor.current
                )
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = lightBlue,
            unfocusedBorderColor = if(state.text.isEmpty()) Color.Gray else lightBlue,
            focusedLabelColor = lightBlue,
            cursorColor = lightBlue
        )
    )
}

@Composable
private fun SignUpButton(
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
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
            text = "Sign Up",
            fontFamily = CodaFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 18.sp
        )
    }
}
