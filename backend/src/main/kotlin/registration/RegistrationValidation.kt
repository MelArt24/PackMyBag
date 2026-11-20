package com.am24.registration

private val emailPattern = Regex(
    """[a-z0-9!#$%&'*+/=?^_`{|}~-]+(?:\.[a-z0-9!#$%&'*+/=?^_`{|}~-]+)*@""" +
        """(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"""
)

fun normalizeEmail(email: String): String = email.trim().lowercase()

fun isValidEmail(email: String): Boolean =
    email.length <= 320 && email.indexOf('@') in 1..64 && emailPattern.matches(email)

fun isValidPassword(password: String): Boolean =
    password.codePointCount(0, password.length) in 8..128

fun isValidNickname(nickname: String): Boolean {
    val trimmedNickname = nickname.trim(' ')
    val characterCount = trimmedNickname.codePointCount(0, trimmedNickname.length)
    return characterCount in 2..50 && '\u0000' !in trimmedNickname
}
