package ru.myfit.mcp

/**
 * Заглушка M1 (ТЗ §12/M3): порт core/mcp донора (McpClient/McpModels/McpChatTools,
 * Streamable-HTTP JSON-RPC 2.0, SSE-разбор parseMcpBody) плюс предзаполнение
 * mcp_servers строкой ВкусВилла (§6.3). Персист серверов — таблица mcp_servers,
 * токены — SecretCipher enc:v1: (отличие от донора, заморожено §3.2).
 */
object McpPlaceholder {
    const val MILESTONE = "M3"
}
