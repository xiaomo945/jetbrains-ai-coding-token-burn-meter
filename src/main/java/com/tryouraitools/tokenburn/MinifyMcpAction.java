package com.tryouraitools.tokenburn;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public final class MinifyMcpAction extends AnAction implements DumbAware {

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        if (project == null || project.getBasePath() == null) return;
        Path root = Path.of(project.getBasePath());

        ProgressManager.getInstance().run(new Task.Backgroundable(project, "Calculating MCP schema minification savings", false) {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    List<TokenBurnAuditor.MinifySummary> list = TokenBurnAuditor.previewWorkspaceSchemas(root);
                    StringBuilder sb = new StringBuilder("# MCP Schema Minification Preview\n\n");
                    if (list.isEmpty()) {
                        sb.append("No mcp.json, .mcp.json, claude_desktop_config.json, or tools.json files found.\n");
                    } else {
                        for (TokenBurnAuditor.MinifySummary s : list) {
                            sb.append(String.format(Locale.US,
                                    "- `%s`: %d -> %d tokens (saved %d tokens / %.1f%%, ~$%.2f/mo per 1,000 Sonnet turns)\n",
                                    s.filePath, s.beforeTokens, s.afterTokens, s.savedTokens, s.savedPct, s.estMonthlyUsdSaved));
                        }
                    }
                    sb.append("\n---\nLive Web Calculator: ").append(TokenBurnAuditor.CALCULATOR_URL);
                    ApplicationManager.getApplication().invokeLater(() ->
                            TokenBurnToolWindowFactory.updateResults(
                                    project,
                                    "Previewed " + list.size() + " MCP schema file(s)",
                                    sb.toString()
                            ));
                } catch (Exception ex) {
                    ApplicationManager.getApplication().invokeLater(() ->
                            TokenBurnToolWindowFactory.updateResults(project, "Preview error: " + ex.getMessage(), ex.toString()));
                }
            }
        });
    }
}
