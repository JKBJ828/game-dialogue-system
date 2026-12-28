package com.dialogue.service;

import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 本机文件系统选择框服务：仅用于本机桌面使用时弹出系统原生文件夹 / 文件选择器，
 * 将用户选中的绝对路径回填到前端输入框。
 */
@Service
public class LocalPathPickerService {

    private static final int PICK_TIMEOUT_SECONDS = 120;

    public Map<String, Object> browse(String mode, String initialPath) throws Exception {
        String normalizedMode = "file".equalsIgnoreCase(mode) ? "file" : "directory";
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Path startDir = resolveInitialDirectory(initialPath);

        if (os.contains("win")) {
            return browseWindows(normalizedMode, startDir);
        }
        if (os.contains("mac")) {
            return browseMac(normalizedMode);
        }
        throw new IllegalStateException("当前操作系统不支持弹出系统选择框，请手动输入路径");
    }

    private Path resolveInitialDirectory(String initialPath) {
        if (initialPath == null || initialPath.isBlank()) {
            return null;
        }
        try {
            Path p = Paths.get(initialPath.trim());
            if (Files.isDirectory(p)) {
                return p;
            }
            if (Files.isRegularFile(p) && p.getParent() != null && Files.isDirectory(p.getParent())) {
                return p.getParent();
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private Map<String, Object> browseWindows(String mode, Path startDir) throws Exception {
        String initDirLiteral = startDir == null ? "" : escapePsSingleQuote(startDir.toAbsolutePath().toString());
        String script;
        if ("file".equals(mode)) {
            script = "$OutputEncoding = [Console]::OutputEncoding = [System.Text.Encoding]::UTF8; "
                    + "Add-Type -AssemblyName System.Windows.Forms; "
                    + "$owner = New-Object System.Windows.Forms.Form; "
                    + "$owner.TopMost = $true; $owner.StartPosition = 'Manual'; $owner.Location = New-Object System.Drawing.Point(-32000,-32000); $owner.Size = New-Object System.Drawing.Size(1,1); $owner.ShowInTaskbar = $false; "
                    + "$owner.Show(); $owner.Activate(); "
                    + "$dlg = New-Object System.Windows.Forms.OpenFileDialog; "
                    + "$dlg.Title = '选择外部剧情 JSON 或 CSV 文件'; "
                    + "$dlg.Filter = 'JSON / CSV 文件 (*.json;*.csv)|*.json;*.csv|所有文件 (*.*)|*.*'; "
                    + (initDirLiteral.isEmpty() ? "" : "$dlg.InitialDirectory = '" + initDirLiteral + "'; ")
                    + "try { if ($dlg.ShowDialog($owner) -eq [System.Windows.Forms.DialogResult]::OK) { [Console]::Write($dlg.FileName) } } finally { $owner.Close(); $owner.Dispose() }";
        } else {
            script = "$OutputEncoding = [Console]::OutputEncoding = [System.Text.Encoding]::UTF8; "
                    + "Add-Type -AssemblyName System.Windows.Forms; "
                    + "$owner = New-Object System.Windows.Forms.Form; "
                    + "$owner.TopMost = $true; $owner.StartPosition = 'Manual'; $owner.Location = New-Object System.Drawing.Point(-32000,-32000); $owner.Size = New-Object System.Drawing.Size(1,1); $owner.ShowInTaskbar = $false; "
                    + "$owner.Show(); $owner.Activate(); "
                    + "$dlg = New-Object System.Windows.Forms.FolderBrowserDialog; "
                    + "$dlg.Description = '选择包含 JSON / CSV 剧情表的文件夹'; "
                    + "$dlg.UseDescriptionForTitle = $true; "
                    + "$dlg.ShowNewFolderButton = $false; "
                    + (initDirLiteral.isEmpty() ? "" : "$dlg.SelectedPath = '" + initDirLiteral + "'; ")
                    + "try { if ($dlg.ShowDialog($owner) -eq [System.Windows.Forms.DialogResult]::OK) { [Console]::Write($dlg.SelectedPath) } } finally { $owner.Close(); $owner.Dispose() }";
        }
        return runPickerCommand(List.of("powershell.exe", "-NoProfile", "-STA", "-Command", script), mode);
    }

    private Map<String, Object> browseMac(String mode) throws Exception {
        String appleScript = "file".equals(mode)
                ? "POSIX path of (choose file with prompt \"选择 JSON / CSV 文件\")"
                : "POSIX path of (choose folder with prompt \"选择剧情数据文件夹\")";
        return runPickerCommand(List.of("osascript", "-e", appleScript), mode);
    }

    private Map<String, Object> runPickerCommand(List<String> command, String mode) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(false);
        Process process = pb.start();
        String stdout;
        try (InputStream in = process.getInputStream()) {
            stdout = readAllUtf8(in);
        }
        boolean finished = process.waitFor(PICK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("系统选择框等待超时，请重试或手动输入路径");
        }
        String selected = stdout == null ? "" : stdout.trim();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mode", mode);
        out.put("cancelled", selected.isEmpty());
        out.put("path", selected);
        return out;
    }

    private String readAllUtf8(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) != -1) {
            buf.write(chunk, 0, n);
        }
        return buf.toString(StandardCharsets.UTF_8);
    }

    private String escapePsSingleQuote(String s) {
        return s.replace("'", "''");
    }
}
