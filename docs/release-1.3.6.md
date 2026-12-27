# Waveform Plotter 1.3.6

Install **clion-waveform-plotter-1.3.6.zip** via CLion Settings → Plugins → Install Plugin from Disk. This is a GitHub release, not a JetBrains Marketplace submission.

ZIP SHA-256: `cde1c090bf4d3a2e109426652afef8fb146d56fbf2845436a0f0be0f2e189906`.
The authoritative plugin version is the value in `build.gradle.kts`, verified against the descriptor inside the built JAR.

本版增加中英文设置、带模拟波形的六步操作引导，以及更清晰的时域、频域和通道数字。无需开发板即可用工具栏的 **?** 体验引导；模拟样本与真实采集隔离。

## Verification

| Area | Scope |
| --- | --- |
| Platform | JDK 21; Gradle wrapper; build target CLion 2024.3.2 (243). The 1.3.6 plugin was loaded locally in CLion 2025.3.3. |
| Data | Ring wraparound, time/value ordering with complete samples, channel limit, duplicate names, clear/reuse; FFT peak, zero padding and silence. |
| RTT | A local TCP peer sent numeric CSV, a wholly invalid row, a partial row and EOF. The invalid row was skipped; the partial row reproduced a channel length of 3 for 4 timestamps. EOF stopped the reader. No OpenOCD RAM scan or board was involved. |
| UI | Settings validation and localization; tour steps, isolation and timer lifecycle; data readouts at 8, 12, 14 and 20 pt in time and FFT views. Swing tests render off-screen. |

### Reproduce on Windows

From the repository root, set `JAVA_HOME` to a JDK 21 and `CLION_HOME` to the unpacked CLion **2024.3.2** IDE (not its JBR). The initial build downloads dependencies. These smoke programs are separate from Gradle's standard test task.

```powershell
.\gradlew.bat check buildPlugin
if ($LASTEXITCODE -ne 0) { throw "Build failed" }
$plugin = (Resolve-Path 'build/idea-sandbox/CL-2024.3.2/plugins/clion-waveform-plotter/lib').Path
foreach ($name in 'CoreSmoke','SettingsSmoke','TourSmoke','TypographySmoke') {
    & "$env:JAVA_HOME/bin/java.exe" '-Djava.awt.headless=true' '-Dfile.encoding=UTF-8' -cp "$plugin/*;$env:CLION_HOME/lib/*" "tools/$name.java"
    if ($LASTEXITCODE -ne 0) { throw "$name failed" }
}
```

## Known Limitations

- **Partial RTT rows:** a missing or nonnumeric field in an otherwise numeric row advances the shared timestamp without advancing that channel. Subsequent points and CSV rows can appear at the wrong time. Send one numeric field per selected channel in a fixed order. Do not rely on timing from malformed captures.
- **Disconnect and reconnect:** on peer EOF the reader clears its running flag. The panel polls status only while running, and the stop path can return before closing stale handles. The UI may still look connected. Clean reconnect under repeated failures has not been validated.
- **Concurrent export:** ring writes are locked; rendering and CSV export read mutable channel references rather than a snapshot. Stop acquisition before exporting a capture intended for analysis.
- **Hardware and compatibility:** no board-level passive/Telnet/RTT regression or multi-version JetBrains Plugin Verifier matrix was run for this release. A requested sample rate and an unbounded install range are not throughput or compatibility guarantees.
