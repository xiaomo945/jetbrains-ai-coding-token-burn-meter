package com.tryouraitools.tokenburn;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TokenBurnAuditor {

    public static final String CALCULATOR_URL = "https://tryouraitools.com/tools/mcp-token-calculator/?utm_source=jetbrains&utm_medium=marketplace&utm_campaign=token_burn_meter_jb";
    public static final String STARTER_PASS_9_URL = "https://www.creem.io/product/prod_34dKCEf27Tx4xWTisGufUx";
    public static final String STARTER_19_URL = "https://www.creem.io/product/prod_6NCTbAQpNbz0gJk1asA9P1";
    public static final String ANNUAL_49_URL = "https://www.creem.io/product/prod_4jslo9QjLAJehF1jED0zLv";
    public static final String FINOPS_PRO_49_URL = "https://www.creem.io/product/prod_3jJIDneSqoc7ERfdSgDAFw";

    public static final String MANAGER_EXPENSE_NOTE =
            "Subject: Expense Reimbursement - AI Coding Token Burn Meter & FinOps Guard ($9-$49)\n\n" +
            "Hi Manager,\n" +
            "I am using AI Coding Token Burn Meter & Cost Guard in our JetBrains IDE to prevent bloated agent rules, oversized MCP tool schemas, and prompt-cache breakers that inflate Claude/GPT bills:\n" +
            "- 30-Day Starter Pass ($9 one-time, no auto-renew): " + STARTER_PASS_9_URL + "\n" +
            "- MCP Security & FinOps Starter ($19/mo): " + STARTER_19_URL + "\n" +
            "- Annual Pro ($49/yr): " + ANNUAL_49_URL + "\n" +
            "- Hosted SecOps & FinOps Pro ($49/mo, 15,000 live checks/mo): " + FINOPS_PRO_49_URL + "\n\n" +
            "Creem issues an instant PDF tax/VAT receipt at checkout for accounting.\n" +
            "Best regards,";

    private static final Set<String> IGNORED_DIRS = Set.of(
            "node_modules", ".git", ".idea", ".gradle", "build", "dist", "target", "out",
            ".venv", "venv", ".next", ".nuxt", "coverage", ".token-burn-audit"
    );

    private static final Set<String> SUPPORTED_EXTS = Set.of(
            ".md", ".txt", ".json", ".js", ".mjs", ".cjs", ".ts", ".tsx", ".jsx", ".py", ".java", ".kt", ".go", ".rs", ".yml", ".yaml"
    );

    private static final Pattern ALWAYS_ON_RULES = Pattern.compile("(?:^|/)(?:\\.cursorrules|claude\\.md|agents\\.md|copilot-instructions\\.md|\\.windsurfrules|\\.clinerules)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MCP_SCHEMA_FILE = Pattern.compile("(?:^|/)(?:mcp\\.json|\\.mcp\\.json|claude_desktop_config\\.json|tools\\.json|mcp-tools\\.json|[^/]+\\.tools\\.json)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PROMPT_CONTEXT = Pattern.compile("\\b(system_prompt|systemPrompt|role\\s*:\\s*['\"]system['\"]|instructions\\s*:|SYSTEM_MESSAGE)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern CACHE_BREAKER = Pattern.compile("\\b(new\\s+Date\\s*\\(\\s*\\)(?:\\.toISOString\\(\\)|\\.toLocaleString\\(\\)|\\.getTime\\(\\))?|Date\\.now\\s*\\(\\s*\\)|Math\\.random\\s*\\(\\s*\\)|uuidv4\\s*\\(\\s*\\)|crypto\\.randomUUID\\s*\\(\\s*\\)|datetime\\.now\\s*\\(\\s*\\)|time\\.time\\s*\\(\\s*\\))");
    private static final Pattern PUNCT = Pattern.compile("[{}\\[\\]():;,=\"']");
    private static final Pattern DESC_FIELD = Pattern.compile("\"description\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern BLOATED_COMMENT_OR_EXAMPLES = Pattern.compile(",?\\s*\"(?:\\$comment|examples|example)\"\\s*:\\s*(?:\"[^\"]*\"|\\[[^\\]]*\\]|\\{[^}]*\\})");

    private TokenBurnAuditor() {}

    public static final class Finding {
        public final String code;
        public final String severity;
        public final String filePath;
        public final int line;
        public final int tokens;
        public final String message;

        public Finding(String code, String severity, String filePath, int line, int tokens, String message) {
            this.code = code;
            this.severity = severity;
            this.filePath = filePath;
            this.line = line;
            this.tokens = tokens;
            this.message = message;
        }
    }

    public static final class AuditResult {
        public final List<String> scannedFiles;
        public final int totalTokens;
        public final List<Finding> findings;
        public final int criticalCount;
        public final int highCount;
        public final int warnCount;

        public AuditResult(List<String> scannedFiles, int totalTokens, List<Finding> findings) {
            this.scannedFiles = scannedFiles;
            this.totalTokens = totalTokens;
            this.findings = findings;
            int c = 0, h = 0, w = 0;
            for (Finding f : findings) {
                if ("CRITICAL".equals(f.severity)) c++;
                else if ("HIGH".equals(f.severity)) h++;
                else w++;
            }
            this.criticalCount = c;
            this.highCount = h;
            this.warnCount = w;
        }
    }

    public static final class MinifySummary {
        public final String filePath;
        public final int beforeTokens;
        public final int afterTokens;
        public final int savedTokens;
        public final double savedPct;
        public final double estMonthlyUsdSaved;

        public MinifySummary(String filePath, int beforeTokens, int afterTokens, int savedTokens, double savedPct, double estMonthlyUsdSaved) {
            this.filePath = filePath;
            this.beforeTokens = beforeTokens;
            this.afterTokens = afterTokens;
            this.savedTokens = savedTokens;
            this.savedPct = savedPct;
            this.estMonthlyUsdSaved = estMonthlyUsdSaved;
        }
    }

    public static int estimateTokens(String text) {
        if (text == null || text.isEmpty()) return 0;
        int punctCount = 0;
        Matcher pm = PUNCT.matcher(text);
        while (pm.find()) punctCount++;
        return Math.max(1, (int) Math.ceil((text.length() + punctCount * 0.35) / 4.0));
    }

    public static double sessionUsd(int tokens, double usdPer1M, int turns) {
        return (tokens / 1_000_000.0) * usdPer1M * turns;
    }

    private static int lineOf(String text, int offset) {
        int line = 1;
        int lim = Math.min(Math.max(0, offset), text.length());
        for (int i = 0; i < lim; i++) {
            if (text.charAt(i) == '\n') line++;
        }
        return line;
    }

    public static boolean isSupportedFile(String relPath) {
        if (relPath == null) return false;
        String norm = relPath.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (ALWAYS_ON_RULES.matcher(norm).find() || MCP_SCHEMA_FILE.matcher(norm).find()) return true;
        int dot = norm.lastIndexOf('.');
        return dot >= 0 && SUPPORTED_EXTS.contains(norm.substring(dot));
    }

    public static AuditResult auditFile(String filePath, String text, int maxRulesTokens, int maxFileTokens) {
        String norm = filePath == null ? "file.ts" : filePath.replace('\\', '/');
        String source = text == null ? "" : text;
        int rulesLimit = maxRulesTokens > 0 ? maxRulesTokens : 2500;
        int fileLimit = maxFileTokens > 0 ? maxFileTokens : 8000;
        int tokens = estimateTokens(source);
        double sonnet50 = sessionUsd(tokens, 3.0, 50);
        double opus50 = sessionUsd(tokens, 15.0, 50);
        List<Finding> findings = new ArrayList<>();

        if (ALWAYS_ON_RULES.matcher(norm).find()) {
            if (tokens > (int) Math.round(rulesLimit * 2.4)) {
                findings.add(new Finding("BURN_ALWAYS_ON_RULES_BLOAT", "CRITICAL", norm, 1, tokens,
                        String.format(Locale.US, "Always-on AI instruction file (%s) is ~%d tokens (~$%.4f/50 Sonnet turns or ~$%.4f/50 Opus turns). Trim below %d tokens.",
                                norm, tokens, sonnet50, opus50, rulesLimit)));
            } else if (tokens > rulesLimit) {
                findings.add(new Finding("BURN_ALWAYS_ON_RULES_BLOAT", "HIGH", norm, 1, tokens,
                        String.format(Locale.US, "Always-on AI instruction file (%s) is ~%d tokens (limit %d). Every chat turn re-pays this overhead.",
                                norm, tokens, rulesLimit)));
            }
        } else if (tokens > (int) Math.round(fileLimit * 1.5)) {
            findings.add(new Finding("BURN_HUGE_CONTEXT_FILE", "HIGH", norm, 1, tokens,
                    String.format(Locale.US, "Oversized file (~%d tokens, ~$%.4f/50 Sonnet turns). Split or exclude via .aiignore / .cursorignore.",
                            tokens, sonnet50)));
        } else if (tokens > fileLimit) {
            findings.add(new Finding("BURN_HUGE_CONTEXT_FILE", "WARN", norm, 1, tokens,
                    String.format(Locale.US, "Large context file (~%d tokens > %d budget). Avoid attaching whole file in multi-turn sessions.",
                            tokens, fileLimit)));
        }

        if (MCP_SCHEMA_FILE.matcher(norm).find()) {
            int toolEntries = countOccurrences(source, "\"inputSchema\"") + countOccurrences(source, "\"parameters\"");
            if (toolEntries > 15) {
                findings.add(new Finding("BURN_BLOATED_MCP_SCHEMA", "HIGH", norm, 1, tokens,
                        "MCP schema exposes " + toolEntries + " tool definitions (~" + tokens + " tokens/turn). Group or prune unused tools to cut 30%-60% token burn."));
            }
            Matcher dm = DESC_FIELD.matcher(source);
            while (dm.find()) {
                String desc = dm.group(1);
                if (desc.length() > 160) {
                    findings.add(new Finding("BURN_BLOATED_MCP_SCHEMA", "HIGH", norm, lineOf(source, dm.start()),
                            estimateTokens(desc),
                            "Tool description is " + desc.length() + " chars (>160). Minify MCP schema prose to lower every-turn input token cost."));
                }
            }
        }

        if (PROMPT_CONTEXT.matcher(source).find()) {
            Matcher cm = CACHE_BREAKER.matcher(source);
            while (cm.find()) {
                findings.add(new Finding("BURN_PROMPT_CACHE_BREAKER", "HIGH", norm, lineOf(source, cm.start()), tokens,
                        "Dynamic value (" + cm.group(1) + ") found in prompt template. Putting timestamps/UUIDs inside system prompts busts prompt caching (up to 90% cost spike)."));
            }
        }

        findings.sort(Comparator.comparingInt(f -> f.line));
        return new AuditResult(List.of(norm), tokens, findings);
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0, idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) != -1) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    public static MinifySummary previewMinifyMcpSchema(String filePath, String rawJson) {
        int before = estimateTokens(rawJson == null ? "" : rawJson);
        String stripped = BLOATED_COMMENT_OR_EXAMPLES.matcher(rawJson == null ? "" : rawJson).replaceAll("");
        Matcher dm = DESC_FIELD.matcher(stripped);
        StringBuffer sb = new StringBuffer();
        while (dm.find()) {
            String clean = dm.group(1).replaceAll("\\s+", " ").trim();
            if (clean.length() > 110) clean = clean.substring(0, 107).trim() + "...";
            dm.appendReplacement(sb, Matcher.quoteReplacement("\"description\": \"" + clean + "\""));
        }
        dm.appendTail(sb);
        String compact = sb.toString().replaceAll("\\s{2,}", " ").trim();
        int after = estimateTokens(compact);
        int saved = Math.max(0, before - after);
        double pct = before > 0 ? Math.round((saved * 1000.0) / before) / 10.0 : 0.0;
        double usdSaved = Math.round(((saved * 1000.0) / 1_000_000.0) * 3.0 * 100.0) / 100.0;
        return new MinifySummary(filePath, before, after, saved, pct, usdSaved);
    }

    public static AuditResult scanWorkspace(Path rootDir) throws IOException {
        List<String> scanned = new ArrayList<>();
        List<Finding> allFindings = new ArrayList<>();
        int[] totalTokens = {0};
        if (rootDir == null || !Files.exists(rootDir)) {
            return new AuditResult(scanned, 0, allFindings);
        }

        Files.walkFileTree(rootDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (!dir.equals(rootDir) && IGNORED_DIRS.contains(dir.getFileName().toString())) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (scanned.size() >= 300) return FileVisitResult.TERMINATE;
                String rel = rootDir.relativize(file).toString().replace('\\', '/');
                if (isSupportedFile(rel) && attrs.size() <= 1_000_000L) {
                    try {
                        String text = Files.readString(file, StandardCharsets.UTF_8);
                        AuditResult r = auditFile(rel, text, 2500, 8000);
                        scanned.add(rel);
                        totalTokens[0] += r.totalTokens;
                        allFindings.addAll(r.findings);
                    } catch (IOException ignored) {
                        // Skip unreadable files
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });

        return new AuditResult(scanned, totalTokens[0], allFindings);
    }

    public static List<MinifySummary> previewWorkspaceSchemas(Path rootDir) throws IOException {
        List<MinifySummary> out = new ArrayList<>();
        if (rootDir == null || !Files.exists(rootDir)) return out;
        Files.walkFileTree(rootDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (!dir.equals(rootDir) && IGNORED_DIRS.contains(dir.getFileName().toString())) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                String rel = rootDir.relativize(file).toString().replace('\\', '/');
                if (MCP_SCHEMA_FILE.matcher(rel).find() && attrs.size() <= 1_000_000L) {
                    try {
                        out.add(previewMinifyMcpSchema(rel, Files.readString(file, StandardCharsets.UTF_8)));
                    } catch (IOException ignored) {
                        // Skip unreadable schema
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return out;
    }

    public static String buildMarkdownReport(AuditResult res) {
        StringBuilder sb = new StringBuilder();
        sb.append("# AI Coding Token Burn & FinOps Audit Report\n\n");
        sb.append("- **Scanned Files**: ").append(res.scannedFiles.size()).append("\n");
        sb.append("- **Total Estimated Tokens**: ").append(res.totalTokens).append("\n");
        sb.append(String.format(Locale.US,
                "- **50-Turn Session Cost (if attached)**: Claude Sonnet ~$%.4f | Claude Opus ~$%.4f | GPT-4o ~$%.4f | Gemini 2.5 Pro ~$%.4f\n",
                sessionUsd(res.totalTokens, 3.0, 50),
                sessionUsd(res.totalTokens, 15.0, 50),
                sessionUsd(res.totalTokens, 2.5, 50),
                sessionUsd(res.totalTokens, 1.25, 50)));
        sb.append("- **Findings**: ")
                .append(res.criticalCount).append(" CRITICAL | ")
                .append(res.highCount).append(" HIGH | ")
                .append(res.warnCount).append(" WARN\n\n");
        if (res.findings.isEmpty()) {
            sb.append("No context bloat, oversized always-on rules, or prompt-cache breakers detected.\n");
        } else {
            sb.append("## Cost Drivers Detected\n\n");
            for (Finding f : res.findings) {
                sb.append("- **[").append(f.severity).append("]** `")
                        .append(f.filePath).append(":").append(f.line).append("` `")
                        .append(f.code).append("`: ").append(f.message).append("\n");
            }
        }
        sb.append("\n---\n");
        sb.append("- **Free Web MCP Token Calculator**: ").append(CALCULATOR_URL).append("\n");
        sb.append("- **30-Day Starter Pass ($9 via Creem, no auto-renew)**: ").append(STARTER_PASS_9_URL).append("\n");
        sb.append("- **Starter ($19/mo via Creem)**: ").append(STARTER_19_URL).append("\n");
        sb.append("- **Annual Pro ($49/yr via Creem)**: ").append(ANNUAL_49_URL).append("\n");
        sb.append("- **Hosted SecOps & FinOps Pro ($49/mo via Creem)**: ").append(FINOPS_PRO_49_URL).append("\n");
        return sb.toString();
    }

    public static String buildSarifJson(AuditResult res) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"version\": \"2.1.0\",\n");
        sb.append("  \"$schema\": \"https://json.schemastore.org/sarif-2.1.0.json\",\n");
        sb.append("  \"runs\": [{\n    \"tool\": { \"driver\": { \"name\": \"AI Coding Token Burn Meter & Cost Guard\", \"informationUri\": \"")
                .append(jsonEscape(CALCULATOR_URL)).append("\" } },\n");
        sb.append("    \"results\": [\n");
        for (int i = 0; i < res.findings.size(); i++) {
            Finding f = res.findings.get(i);
            String level = "CRITICAL".equals(f.severity) ? "error" : ("HIGH".equals(f.severity) ? "warning" : "note");
            sb.append("      { \"ruleId\": \"").append(jsonEscape(f.code))
                    .append("\", \"level\": \"").append(level)
                    .append("\", \"message\": { \"text\": \"").append(jsonEscape(f.message))
                    .append("\" }, \"locations\": [{ \"physicalLocation\": { \"artifactLocation\": { \"uri\": \"")
                    .append(jsonEscape(f.filePath)).append("\" }, \"region\": { \"startLine\": ")
                    .append(Math.max(1, f.line)).append(" } } }] }")
                    .append(i + 1 < res.findings.size() ? "," : "").append("\n");
        }
        sb.append("    ]\n  }]\n}\n");
        return sb.toString();
    }

    public static String jsonEscape(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.toString();
    }
}
