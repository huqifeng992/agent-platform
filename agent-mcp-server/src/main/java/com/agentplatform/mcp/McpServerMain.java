package com.agentplatform.mcp;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * MCP Server 入口：通过 stdio 按行读取 JSON-RPC 请求并写回响应（stdout 只输出协议消息）。
 *
 * <p>运行：{@code java -jar agent-mcp-server/target/agent-mcp-server-0.3.0-SNAPSHOT.jar}
 */
public final class McpServerMain {

    private McpServerMain() {
    }

    public static void main(String[] args) throws IOException {
        McpServerHandler handler = McpServerHandler.createDefault();
        System.err.println("[mcp] " + McpServerHandler.SERVER_NAME + " " + McpServerHandler.SERVER_VERSION + " started (stdio)");

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        PrintWriter out = new PrintWriter(System.out, true, StandardCharsets.UTF_8);

        String line;
        while ((line = in.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            Optional<String> response;
            try {
                response = handler.handle(line);
            } catch (RuntimeException e) {
                System.err.println("[mcp] 处理请求失败: " + e.getMessage());
                continue;
            }
            if (response.isPresent()) {
                out.println(response.get());
                out.flush();
            }
        }
    }
}
