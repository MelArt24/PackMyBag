package com.am24.registration

import com.password4j.Argon2Function
import com.password4j.Password
import com.password4j.types.Argon2

fun hash(password: String): String {
    val argon2 = Argon2Function.getInstance(
        19456,
        2,
        1,
        32,
        Argon2.ID,
        19
    )

    return Password.hash(password).addRandomSalt(16).with(argon2).result
}

internal fun verifyPassword(password: String, storedHash: String): Boolean =
    Password.check(password, storedHash).with(Argon2Function.getInstanceFromHash(storedHash))

