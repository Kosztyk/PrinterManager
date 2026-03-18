package com.pswidersk

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.nio.file.Files
import java.nio.file.Paths
import java.sql.Connection
import javax.sql.DataSource

object DatabaseFactory {
    lateinit var dataSource: HikariDataSource
        private set

    fun init() {
        if (::dataSource.isInitialized) return

        val host = System.getenv("DB_HOST") ?: throw IllegalStateException("DB_HOST is required")
        val port = (System.getenv("DB_PORT") ?: "5432").toInt()
        val dbName = System.getenv("DB_NAME") ?: throw IllegalStateException("DB_NAME is required")
        val user = System.getenv("DB_USER") ?: throw IllegalStateException("DB_USER is required")
        val password = System.getenv("DB_PASSWORD") ?: throw IllegalStateException("DB_PASSWORD is required")
        val jdbcUrl = "jdbc:postgresql://$host:$port/$dbName"

        val config = HikariConfig().apply {
            this.jdbcUrl = jdbcUrl
            username = user
            this.password = password
            driverClassName = "org.postgresql.Driver"
            maximumPoolSize = (System.getenv("DB_POOL_SIZE") ?: "10").toInt()
            minimumIdle = 1
            isAutoCommit = true
            validate()
        }
        dataSource = HikariDataSource(config)
        runSchema()
    }

    fun connection(): Connection = dataSource.connection
    fun source(): DataSource = dataSource

    private fun runSchema() {
        val schemaPath = Paths.get("/app/db/schema.sql")
        if (!Files.exists(schemaPath)) {
            throw IllegalStateException("Schema file not found at $schemaPath")
        }
        val sql = Files.readString(schemaPath)
        val statements = sql.split(';')
            .map { it.trim() }
            .filter { it.isNotBlank() }

        connection().use { conn ->
            statements.forEach { statementSql ->
                conn.createStatement().use { stmt ->
                    stmt.execute(statementSql)
                }
            }
        }
    }
}
