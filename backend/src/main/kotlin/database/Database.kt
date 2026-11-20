package com.am24.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped

fun createDataSource(jdbcUrl: String, username: String, password: String): HikariDataSource {
    val config = HikariConfig().apply {
        setJdbcUrl(jdbcUrl)
        setUsername(username)
        setPassword(password)
    }

    return HikariDataSource(config)
}

fun Application.createDatabasePool(): HikariDataSource {
    val jdbcUrl = environment.config.property("database.jdbcUrl").getString()
    val username = environment.config.property("database.username").getString()
    val password = environment.config.property("database.password").getString()

    val pool = createDataSource(
        jdbcUrl = jdbcUrl,
        username = username,
        password = password,
    )

    monitor.subscribe(ApplicationStopped) {
        pool.close()
    }

    return pool
}