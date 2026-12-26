package com.tryouraitools.tokenburn;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TokenBurnAuditorTest {

    @Test
    void detectsAlwaysOnRulesBloatAndCacheBreaker() {
        String bigRules = "Follow these strict instructions.\n".repeat(400);
        TokenBurnAuditor.AuditResult res = TokenBurnAuditor.auditFile("CLAUDE.md", bigRules, 2500, 8000);
        assertTrue(res.findings.stream().anyMatch(f -> "BURN_ALWAYS_ON_RULES_BLOAT".equals(f.code)));

        String prompt = "const systemPrompt = `Today is ${new Date().toISOString()}`;";
        TokenBurnAuditor.AuditResult cb = TokenBurnAuditor.auditFile("src/agent.js", prompt, 2500, 8000);
        assertTrue(cb.findings.stream().anyMatch(f -> "BURN_PROMPT_CACHE_BREAKER".equals(f.code)));
    }

    @Test
    void previewsMcpSchemaMinificationAndBuildsCompliantReports() {
        String bloated = """
                {
                  "$comment": "very verbose schema metadata comment",
                  "tools": [{
                    "name": "audit_repo",
                    "description": "This tool inspects every single file across your entire repository and returns an extremely detailed verbose summary that wastes tons of tokens on every turn when left unminified.",
                    "inputSchema": { "type": "object" }
                  }]
                }
                """;
        TokenBurnAuditor.AuditResult r = TokenBurnAuditor.auditFile("mcp.json", bloated, 2500, 8000);
        assertTrue(r.findings.stream().anyMatch(f -> "BURN_BLOATED_MCP_SCHEMA".equals(f.code)));

        TokenBurnAuditor.MinifySummary ms = TokenBurnAuditor.previewMinifyMcpSchema("mcp.json", bloated);
        assertTrue(ms.savedTokens > 0);
        assertTrue(ms.afterTokens < ms.beforeTokens);

        String md = TokenBurnAuditor.buildMarkdownReport(r);
        String sarif = TokenBurnAuditor.buildSarifJson(r);
        assertTrue(sarif.contains("\"version\": \"2.1.0\""));
        assertTrue(md.contains("prod_34dKCEf27Tx4xWTisGufUx"));
        assertFalse(md.contains("useaitools.me"));
        assertFalse(md.contains("\u2014"));
    }
}
