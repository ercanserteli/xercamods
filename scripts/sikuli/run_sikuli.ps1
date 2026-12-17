# Supervises a SikuliX GUI test run against a dev server with two dev clients; usage is documented in AGENTS.md
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$Worktree,
    [Parameter(Mandatory = $true)][ValidateSet('music', 'paint')][string]$Mod,
    [switch]$Wait,
    [string]$Tests,
    [string]$SikuliJar = (Join-Path $env:USERPROFILE 'Desktop\sikulixide-2.0.5-win.jar'),
    [string]$Java = 'java',
    [string]$Javac = 'javac',
    [int]$StartupTimeoutSec = 900,
    [int]$HudSettleSec = 8,
    [int]$TestTimeoutSec = 1800,
    [string]$RunDir,
    [switch]$Supervise
)

$ErrorActionPreference = 'Stop'

$Mods = @{
    music = @{ Module = 'XercaMusicMod'; Bundle = 'music' }
    paint = @{ Module = 'XercaPaintMod'; Bundle = 'painting' }
}
$WorldName = 'SikuliTest'
$TesterName = 'SikuliTester'
$PeerName = 'SikuliPeer'
# Relative to the module; the mods keep client files in the working directory, so the peer cannot share the tester's
$ServerRunDir = 'run/sikuli-server'
$PeerRunDir = 'run/sikuli-peer'
# Behind the tester, out of its first-person and third-person-back views but well within the mods' packet ranges
$PeerPlacement = "execute at $TesterName run tp $PeerName ~ ~ ~-6 0 0"
$PassMarker = 'SIKULI_PASS'
$ClientSize = @(854, 480)
$LockPath = Join-Path ([IO.Path]::GetTempPath()) 'xercamods-sikuli.lock'
$TopLevelTest = '(?m)^(?:#[ \t]*)?((test\w+)\(.*)$'
$CraftingPrompt = '(?m)^([ \t]*)popup\("Place and use the crafting table\.?"\)(?=[ \t]*\r?$)'
$CraftingHandoff = 'win.type("t"); win.paste("/setblock ~ ~ ~2 minecraft:crafting_table"); win.type(Key.ENTER); wait(0.5); ' +
        'win.type("t"); win.paste("/tp @s ~ ~ ~ 0 30"); win.type(Key.ENTER); wait(1); mouseDown(Button.RIGHT); mouseUp(Button.RIGHT); wait(1); ' +
        'hover(Location(win.getX() + 20, win.getY() + 60))'
$AppBootstrap = '(?m)^[^\r\n]*switchApp\("Minecraft"\)'
# Inserted before the bundle's switchApp line so the tests above it keep their line numbers
$WindowPrelude = @'
import sys
sys.path.append(r"{0}")
from xercamods.sikuli import MinecraftWindow


def useMinecraftWindow():
    window = MinecraftWindow.attach()
    use(window)
    globals()['atMouse'] = window.getMouseLocation
    return window


'@
$TestOptions = [ordered]@{
    onboardAccessibility = 'false'
    tutorialStep = 'none'
    lang = 'en_us'
    guiScale = '0'
    fullscreen = 'false'
    pauseOnLostFocus = 'false'
    # The first multiplayer join otherwise shows the social interactions toast
    joinedFirstServer = 'true'
    # Vsync throttles a covered window to about 24 frames per second, and Minecraft only handles input once per frame
    enableVsync = 'false'
    maxFps = '120'
    soundCategory_music = '0.0'
    soundCategory_master = '0.5'
}

$Worktree = (Resolve-Path -LiteralPath $Worktree).Path
$ModuleDir = Join-Path $Worktree $Mods[$Mod].Module
$properties = Get-Content -LiteralPath (Join-Path $ModuleDir 'gradle.properties') -Raw
$IsForge = $properties -match '(?m)^forge_version\s*='
$suffix = if ($IsForge) { 'creative' } elseif ($properties -match '(?m)^neo_version\s*=') { 'neoforge' } else { 'fabric' }
$BundleName = "$($Mods[$Mod].Bundle)-$suffix"
$BundleDir = Join-Path $Worktree "scripts\sikuli\$BundleName.sikuli"
$minecraftVersion = [regex]::Match($properties, '(?m)^minecraft_version\s*=\s*(\d+\.\d+)').Groups[1].Value
$UseSdlInput = $minecraftVersion -and [version]$minecraftVersion -ge [version]'26.3'
$ModernWorldVersion = if ($UseSdlInput) { '26.3' } elseif ($minecraftVersion -eq '26.2') { '26.2' } elseif ($minecraftVersion -eq '26.1') { '26.1.2' }
$ModernDataVersion = @{ '26.1.2' = 4790; '26.2' = 4903; '26.3' = 5023 }
$Utf8 = New-Object Text.UTF8Encoding $false
$TestNames = @($Tests -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ })

function Get-Quoted([string]$Text) {
    '"' + $Text + '"'
}

function Write-Utf8([string]$Path, [string]$Text) {
    [IO.File]::WriteAllText($Path, $Text, $Utf8)
}

function New-Status {
    [ordered]@{
        state = 'running'
        phase = 'queued'
        mod = $Mod
        worktree = $Worktree
        bundle = $BundleDir
        runDir = $RunDir
        tests = $TestNames
        supervisorPid = $null
        clientPid = $null
        peerPid = $null
        startedAt = (Get-Date).ToString('o')
        updatedAt = $null
        finishedAt = $null
        craftingHandoffs = $null
        sikuliExitCode = $null
        passMarker = $false
        error = $null
        errorLine = $null
        errorSource = $null
        errorDetail = @()
        screenshot = $null
        logs = [ordered]@{
            supervisor = Join-Path $RunDir 'supervisor.log'
            server = Join-Path $RunDir 'server.log'
            peer = Join-Path $RunDir 'peer.log'
            client = Join-Path $RunDir 'client.log'
            sikuli = Join-Path $RunDir 'sikuli.log'
            sikuliErr = Join-Path $RunDir 'sikuli.err.log'
        }
        clientLogTail = @()
        peerLogTail = @()
        serverLogTail = @()
    }
}

function Save-Status {
    $Status.updatedAt = (Get-Date).ToString('o')
    $tmp = "$StatusPath.tmp"
    Write-Utf8 $tmp ($Status | ConvertTo-Json -Depth 4)
    for ($i = 0; ; $i++) {
        try {
            Move-Item -LiteralPath $tmp -Destination $StatusPath -Force
            return
        } catch {
            if ($i -ge 20) { throw }
            Start-Sleep -Milliseconds 100
        }
    }
}

function Read-Status([string]$Path) {
    for ($i = 0; $i -lt 10; $i++) {
        try { return Get-Content -LiteralPath $Path -Raw | ConvertFrom-Json } catch { Start-Sleep -Milliseconds 200 }
    }
    $null
}

if (-not $Supervise) {
    foreach ($path in @($ModuleDir, $BundleDir)) {
        if (-not (Test-Path -LiteralPath $path)) { throw "Not found: $path" }
    }
    $RunDir = Join-Path $ModuleDir ('run\sikuli\' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
    New-Item -ItemType Directory -Path $RunDir -Force | Out-Null
    $StatusPath = Join-Path $RunDir 'status.json'
    $Status = New-Status
    Save-Status

    $argList = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', (Get-Quoted $PSCommandPath), '-Supervise',
        '-RunDir', (Get-Quoted $RunDir), '-Worktree', (Get-Quoted $Worktree), '-Mod', $Mod,
        '-SikuliJar', (Get-Quoted $SikuliJar), '-Java', (Get-Quoted $Java), '-Javac', (Get-Quoted $Javac),
        '-StartupTimeoutSec', $StartupTimeoutSec, '-HudSettleSec', $HudSettleSec, '-TestTimeoutSec', $TestTimeoutSec)
    if ($TestNames.Count) { $argList += @('-Tests', ($TestNames -join ',')) }
    $supervisor = Start-Process -FilePath (Get-Process -Id $PID).Path -ArgumentList $argList -WindowStyle Hidden -PassThru
    Write-Output "Run directory: $RunDir"
    Write-Output "Status file:   $StatusPath"
    if (-not $Wait) { exit 0 }

    $lastPhase = ''
    while ($true) {
        Start-Sleep -Seconds 5
        $current = Read-Status $StatusPath
        if ($current -and $current.phase -ne $lastPhase) {
            $lastPhase = $current.phase
            Write-Output ('{0:HH:mm:ss} phase {1}' -f (Get-Date), $lastPhase)
        }
        if ($current -and $current.state -ne 'running') {
            Get-Content -LiteralPath $StatusPath -Raw
            if ($current.state -eq 'passed') { exit 0 } else { exit 1 }
        }
        if ($supervisor.HasExited) {
            Write-Output "Supervisor exited without a terminal status (exit code $($supervisor.ExitCode))"
            exit 2
        }
    }
}

Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.Text;

public static class SikuliWin32 {
    [StructLayout(LayoutKind.Sequential)]
    public struct RECT { public int Left, Top, Right, Bottom; }

    [StructLayout(LayoutKind.Sequential)]
    public struct POINT { public int X, Y; }

    [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] static extern bool SetForegroundWindow(IntPtr hWnd);
    [DllImport("user32.dll")] static extern bool ShowWindow(IntPtr hWnd, int cmd);
    [DllImport("user32.dll")] static extern bool IsIconic(IntPtr hWnd);
    [DllImport("user32.dll")] static extern bool GetClipCursor(out RECT rect);
    [DllImport("user32.dll")] static extern bool ClipCursor(IntPtr rect);
    [DllImport("user32.dll")] static extern bool GetWindowRect(IntPtr hWnd, out RECT rect);
    [DllImport("user32.dll")] static extern bool GetClientRect(IntPtr hWnd, out RECT rect);
    [DllImport("user32.dll")] static extern bool ClientToScreen(IntPtr hWnd, ref POINT point);
    [DllImport("user32.dll")] static extern bool SetWindowPos(IntPtr hWnd, IntPtr after, int x, int y, int cx, int cy, uint flags);
    [DllImport("user32.dll")] static extern bool PostMessage(IntPtr hWnd, uint msg, IntPtr wParam, IntPtr lParam);
    [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr hWnd, IntPtr hdc, uint flags);
    [DllImport("user32.dll")] static extern int GetSystemMetrics(int index);
    [DllImport("user32.dll")] static extern void keybd_event(byte vk, byte scan, uint flags, UIntPtr extra);
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr hWnd, IntPtr processId);
    [DllImport("kernel32.dll")] static extern uint GetCurrentThreadId();
    [DllImport("user32.dll")] static extern bool AttachThreadInput(uint attach, uint attachTo, bool doAttach);
    [DllImport("user32.dll")] static extern IntPtr SetActiveWindow(IntPtr hWnd);
    [DllImport("user32.dll")] static extern bool GetGUIThreadInfo(uint thread, ref GUITHREADINFO info);
    [DllImport("user32.dll")] static extern bool EnumThreadWindows(uint thread, EnumWindowsProc proc, IntPtr lParam);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetClassName(IntPtr hWnd, StringBuilder name, int max);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetWindowText(IntPtr hWnd, StringBuilder text, int max);

    delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);

    [StructLayout(LayoutKind.Sequential)]
    struct GUITHREADINFO {
        public int cbSize, flags;
        public IntPtr hwndActive, hwndFocus, hwndCapture, hwndMenuOwner, hwndMoveSize, hwndCaret;
        public RECT rcCaret;
    }

    public static bool IsSdlWindow(IntPtr hWnd) {
        StringBuilder name = new StringBuilder(64);
        GetClassName(hWnd, name, name.Capacity);
        return name.ToString() == "SDL_app";
    }

    // Tapping Alt first lets a background process take the foreground
    public static bool Focus(IntPtr hWnd) {
        if (GetForegroundWindow() == hWnd) return true;
        keybd_event(0x12, 0x38, 0, UIntPtr.Zero);
        keybd_event(0x12, 0x38, 2, UIntPtr.Zero);
        SetForegroundWindow(hWnd);
        return GetForegroundWindow() == hWnd;
    }

    // GLFW counts its window as focused while it is the active window of its thread, even behind other windows, and then grabs the real cursor
    public static bool IsGlfwFocused(IntPtr hWnd) {
        GUITHREADINFO info = new GUITHREADINFO();
        info.cbSize = Marshal.SizeOf(info);
        return GetGUIThreadInfo(GetWindowThreadProcessId(hWnd, IntPtr.Zero), ref info) && info.hwndActive == hWnd;
    }

    // Activates GLFW's hidden helper window on the client thread instead, which only an input attachment can do from outside
    public static bool Unfocus(IntPtr hWnd) {
        uint thread = GetWindowThreadProcessId(hWnd, IntPtr.Zero);
        IntPtr helper = IntPtr.Zero;
        EnumThreadWindows(thread, (w, l) => {
            StringBuilder name = new StringBuilder(64);
            GetClassName(w, name, name.Capacity);
            // LWJGL 3.3.1 uses the same GLFW30 class for the game and its hidden message window.
            if (name.ToString() == "GLFW30") {
                GetWindowText(w, name, name.Capacity);
                if (name.ToString() != "GLFW message window") return true;
            } else if (name.ToString() != "GLFW3 Helper") return true;
            helper = w;
            return false;
        }, IntPtr.Zero);
        uint me = GetCurrentThreadId();
        if (helper == IntPtr.Zero || !AttachThreadInput(me, thread, true)) return false;
        try { SetActiveWindow(helper); } finally { AttachThreadInput(me, thread, false); }
        return !IsGlfwFocused(hWnd);
    }

    // Minecraft only sends mouse moves and drags to screens while it thinks it is focused, but GLFW re-grabs a grabbed cursor on WM_SETFOCUS
    public static void PostFocus(IntPtr hWnd) {
        PostMessage(hWnd, 0x0007, IntPtr.Zero, IntPtr.Zero);
    }

    // A zero virtual key keeps TranslateMessage from typing a character, and GLFW reads the key from the scancode
    public static void PostKey(IntPtr hWnd, int scancode) {
        PostMessage(hWnd, 0x0100, IntPtr.Zero, new IntPtr(1L | ((long)scancode << 16)));
        PostMessage(hWnd, 0x0101, IntPtr.Zero, new IntPtr(1L | ((long)scancode << 16) | (3L << 30)));
    }

    // GLFW clips the cursor to the window only while it grabs the mouse, i.e. in-game with no screen open
    public static bool IsMouseGrabbed(IntPtr hWnd) {
        RECT clip, win;
        if (!GetClipCursor(out clip) || !GetWindowRect(hWnd, out win)) return false;
        bool wholeScreen = clip.Right - clip.Left >= GetSystemMetrics(78) && clip.Bottom - clip.Top >= GetSystemMetrics(79);
        return !wholeScreen && clip.Left >= win.Left && clip.Top >= win.Top && clip.Right <= win.Right && clip.Bottom <= win.Bottom;
    }

    public static void ReleaseCursor() {
        ClipCursor(IntPtr.Zero);
    }

    public static void SendToBack(IntPtr hWnd) {
        SetWindowPos(hWnd, new IntPtr(1), 0, 0, 0, 0, 0x0001 | 0x0002 | 0x0010);
    }

    // Minecraft centers every window, and IsMouseGrabbed cannot tell two windows with the same rectangle apart
    public static void Offset(IntPtr hWnd, int dx, int dy) {
        RECT r;
        GetWindowRect(hWnd, out r);
        SetWindowPos(hWnd, IntPtr.Zero, r.Left + dx, r.Top + dy, 0, 0, 0x0001 | 0x0004 | 0x0010);
    }

    // A minimized window stops rendering, which would blank the captures
    public static bool Unminimize(IntPtr hWnd) {
        if (!IsIconic(hWnd)) return false;
        ShowWindow(hWnd, 4);
        SendToBack(hWnd);
        return true;
    }

    public static int[] ClientSize(IntPtr hWnd) {
        RECT r;
        GetClientRect(hWnd, out r);
        return new[] { r.Right - r.Left, r.Bottom - r.Top };
    }

    // Client offset and size within the window, then the window size
    public static int[] ClientBox(IntPtr hWnd) {
        RECT win, client;
        POINT origin = new POINT();
        GetWindowRect(hWnd, out win);
        GetClientRect(hWnd, out client);
        ClientToScreen(hWnd, ref origin);
        return new[] { origin.X - win.Left, origin.Y - win.Top, client.Right, client.Bottom, win.Right - win.Left, win.Bottom - win.Top };
    }
}
'@

$StatusPath = Join-Path $RunDir 'status.json'
$Status = New-Status
$Status.supervisorPid = $PID
$SupervisorLog = $Status.logs.supervisor
$LastBeat = Get-Date
$HoldsLock = $false
$ServerGradle = $null
$PeerGradle = $null
$Gradle = $null
$Peer = $null
$Client = $null
$SdlClient = $false
$Sikuli = $null
$Rcon = $null
$ServerPort = 0
$RconPort = 0
$RconPassword = [guid]::NewGuid().ToString('N')

function Write-Log([string]$Message) {
    [IO.File]::AppendAllText($SupervisorLog, ('{0:HH:mm:ss} {1}{2}' -f (Get-Date), $Message, [Environment]::NewLine), $Utf8)
}

function Set-Phase([string]$Phase) {
    $Status.phase = $Phase
    Write-Log "phase $Phase"
    Save-Status
}

function Update-Heartbeat {
    if (((Get-Date) - $script:LastBeat).TotalSeconds -ge 5) {
        $script:LastBeat = Get-Date
        Assert-Connected
        Save-Status
    }
}

function Enter-Lock {
    if (Test-Path -LiteralPath $LockPath) {
        $holder = try { Get-Content -LiteralPath $LockPath -Raw | ConvertFrom-Json } catch { $null }
        $alive = $holder -and (Get-Process -Id $holder.pid -ErrorAction SilentlyContinue | Where-Object { $_.ProcessName -match '^(pwsh|powershell)$' })
        if ($alive) { throw "Another Sikuli run is active: $($holder.runDir)" }
        Remove-Item -LiteralPath $LockPath -Force
    }
    $stream = [IO.File]::Open($LockPath, 'CreateNew', 'Write')
    $bytes = $Utf8.GetBytes((@{ pid = $PID; runDir = $RunDir } | ConvertTo-Json -Compress))
    $stream.Write($bytes, 0, $bytes.Length)
    $stream.Dispose()
    $script:HoldsLock = $true
}

function Get-MinecraftWindows {
    Get-Process | Where-Object { $_.MainWindowTitle -like '*Minecraft*' }
}

# Both clients share a title, so each is told apart by the username on its command line
function Find-Client([string]$Name) {
    Get-Process -Name java, javaw -ErrorAction SilentlyContinue |
            Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero -and $_.MainWindowTitle -like 'Minecraft*' } |
            Where-Object { (Get-CimInstance Win32_Process -Filter "ProcessId = $($_.Id)").CommandLine -match "--username $Name\b" } |
            Select-Object -First 1
}

function Assert-Running([string]$Name, $GradleProcess, $GameProcess, [string]$Doing) {
    if ($GradleProcess -and ($GradleProcess.HasExited -or ($GameProcess -and $GameProcess.HasExited))) {
        throw "$Name exited $Doing (gradle exit code $(if ($GradleProcess.HasExited) { $GradleProcess.ExitCode } else { 'n/a' }))"
    }
}

function Assert-Alive([string]$Doing) {
    Assert-Running 'The server' $ServerGradle $null $Doing
    Assert-Running 'The peer client' $PeerGradle $Peer $Doing
    Assert-Running 'The test client' $Gradle $Client $Doing
}

function Start-Gradle([string]$Arguments, [string]$Log) {
    $cmdArgs = "/d /c .\gradlew.bat --console=plain $Arguments > `"$Log`" 2>&1"
    $process = Start-Process -FilePath $env:ComSpec -ArgumentList $cmdArgs -WorkingDirectory $ModuleDir -WindowStyle Hidden -PassThru
    $null = $process.Handle
    $process
}

# Both listeners stay open until every port is read, so the ports differ
function Get-FreePorts([int]$Count) {
    $listeners = @(1..$Count | ForEach-Object { $l = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0); $l.Start(); $l })
    $ports = @($listeners | ForEach-Object { $_.LocalEndpoint.Port })
    $listeners | ForEach-Object { $_.Stop() }
    $ports
}

# Packets are a little-endian length, id, type and NUL-terminated body; the server echoes the id, or sends -1 for a bad password
function Send-Rcon([int]$Type, [string]$Body) {
    $Rcon.Id++
    $payload = $Utf8.GetBytes($Body)
    $packet = New-Object IO.MemoryStream
    $writer = [IO.BinaryWriter]::new($packet)
    $writer.Write([int](10 + $payload.Length))
    $writer.Write([int]$Rcon.Id)
    $writer.Write($Type)
    $writer.Write($payload)
    $writer.Write([uint16]0)
    $writer.Flush()
    # Minecraft drops the connection unless a packet arrives in a single read
    $Rcon.Stream.Write($packet.ToArray(), 0, [int]$packet.Length)
    $length = $Rcon.Reader.ReadInt32()
    $reply = $Rcon.Reader.ReadBytes($length)
    if ($reply.Length -lt $length) { throw 'The server closed the RCON connection' }
    $id = [BitConverter]::ToInt32($reply, 0)
    if ($id -ne $Rcon.Id) { throw "RCON answered request $($Rcon.Id) with id $id" }
    $Utf8.GetString($reply, 8, $length - 10)
}

# One connection serves the whole run, since the server logs every RCON connection
function Connect-Rcon {
    $tcp = New-Object Net.Sockets.TcpClient
    try {
        $tcp.Connect([Net.IPAddress]::Loopback, $RconPort)
        $stream = $tcp.GetStream()
        $stream.ReadTimeout = 30000
        $script:Rcon = @{ Tcp = $tcp; Stream = $stream; Reader = [IO.BinaryReader]::new($stream); Id = 0 }
        $null = Send-Rcon 3 $RconPassword
    } catch {
        $tcp.Dispose()
        $script:Rcon = $null
        throw
    }
}

function Invoke-Rcon([string]$Command) {
    Send-Rcon 2 $Command
}

function Get-OfflinePlayers {
    $online = Invoke-Rcon 'list'
    @($PeerName, $TesterName | Where-Object { $online -notmatch "\b$_\b" })
}

function Assert-Online([string]$Doing) {
    $offline = @(Get-OfflinePlayers)
    if ($offline.Count) { throw "$($offline -join ' and ') left the server $Doing" }
}

# The server logs the reason whenever it drops a client, such as a failed handshake or a packet it could not handle
function Assert-Connected {
    if (-not $ServerGradle) { return }
    $lost = Get-Content -LiteralPath $Status.logs.server -ErrorAction SilentlyContinue |
            Select-String -Pattern "\b($TesterName|$PeerName)\b.* lost connection: (.*)" | Select-Object -First 1
    if ($lost) { throw "$($lost.Matches[0].Groups[1].Value) lost connection: $($lost.Matches[0].Groups[2].Value)" }
}

function New-ServerDir([string]$Dir) {
    New-Item -ItemType Directory -Path $Dir -Force | Out-Null
    Write-Utf8 (Join-Path $Dir 'eula.txt') "eula=true`n"
    $properties = [ordered]@{
        'online-mode' = 'false'
        'enforce-secure-profile' = 'false'
        # Newer servers turn the whitelist on by default
        'white-list' = 'false'
        # Loopback only, so Java needs no firewall exception
        'server-ip' = '127.0.0.1'
        'server-port' = $ServerPort
        'enable-rcon' = 'true'
        'rcon.port' = $RconPort
        'rcon.password' = $RconPassword
        'broadcast-rcon-to-ops' = 'false'
        'level-name' = $WorldName
        'gamemode' = 'creative'
        'difficulty' = 'peaceful'
        'spawn-protection' = '0'
    }
    Write-Utf8 (Join-Path $Dir 'server.properties') ((@($properties.Keys | ForEach-Object { "$_=$($properties[$_])" }) -join "`n") + "`n")
    New-TestWorld (Join-Path $Dir $WorldName)
}

function Set-TestOptions([string]$Path) {
    $lines = if (Test-Path -LiteralPath $Path) { [IO.File]::ReadAllLines($Path) } else { @() }
    $seen = @{ }
    $out = New-Object Collections.Generic.List[string]
    foreach ($line in $lines) {
        $key = $line.Split(':', 2)[0]
        if ($TestOptions.Contains($key)) {
            $seen[$key] = $true
            $out.Add("${key}:$($TestOptions[$key])")
        } else {
            $out.Add($line)
        }
    }
    foreach ($key in $TestOptions.Keys) {
        if (-not $seen[$key]) { $out.Add("${key}:$($TestOptions[$key])") }
    }
    Write-Utf8 $Path (($out -join "`n") + "`n")
}

function Write-BigEndian([IO.Stream]$Stream, [byte[]]$Bytes) {
    if ([BitConverter]::IsLittleEndian) { [Array]::Reverse($Bytes) }
    $Stream.Write($Bytes, 0, $Bytes.Length)
}

function Get-NbtType($Value) {
    if ($Value -is [byte]) { return 1 }
    if ($Value -is [int]) { return 3 }
    if ($Value -is [long]) { return 4 }
    if ($Value -is [string]) { return 8 }
    if ($Value -is [Collections.IDictionary]) { return 10 }
    if ($Value -is [Collections.IList]) { return 9 }
    throw "No NBT type for $($Value.GetType())"
}

function Write-NbtString([IO.Stream]$Stream, [string]$Text) {
    $bytes = $Utf8.GetBytes($Text)
    Write-BigEndian $Stream ([BitConverter]::GetBytes([uint16]$bytes.Length))
    $Stream.Write($bytes, 0, $bytes.Length)
}

function Write-NbtPayload([IO.Stream]$Stream, $Value) {
    switch (Get-NbtType $Value) {
        1 { $Stream.WriteByte($Value) }
        3 { Write-BigEndian $Stream ([BitConverter]::GetBytes([int]$Value)) }
        4 { Write-BigEndian $Stream ([BitConverter]::GetBytes([long]$Value)) }
        8 { Write-NbtString $Stream $Value }
        9 {
            $Stream.WriteByte($(if ($Value.Count) { Get-NbtType $Value[0] } else { 0 }))
            Write-BigEndian $Stream ([BitConverter]::GetBytes([int]$Value.Count))
            foreach ($item in $Value) { Write-NbtPayload $Stream $item }
        }
        10 {
            foreach ($key in $Value.Keys) {
                $Stream.WriteByte((Get-NbtType $Value[$key]))
                Write-NbtString $Stream $key
                Write-NbtPayload $Stream $Value[$key]
            }
            $Stream.WriteByte(0)
        }
    }
}

function Write-NbtFile([string]$Path, [Collections.IDictionary]$Root) {
    $nbt = New-Object IO.MemoryStream
    $nbt.WriteByte(10)
    Write-NbtString $nbt ''
    Write-NbtPayload $nbt $Root
    $file = [IO.File]::Create($Path)
    $gzip = New-Object IO.Compression.GZipStream($file, [IO.Compression.CompressionMode]::Compress)
    try { $nbt.WriteTo($gzip) } finally { $gzip.Dispose(); $file.Dispose(); $nbt.Dispose() }
}

# Minecraft 26.1 and later require confirmation before opening saves with the old directory layout
function New-ModernTestWorld([string]$Dir, [array]$Layers) {
    $dataVersion = [int]$ModernDataVersion[$ModernWorldVersion]
    $data = [Collections.Specialized.OrderedDictionary]::new([StringComparer]::Ordinal)
    $levelTags = [ordered]@{
        DataVersion = $dataVersion
        version = [int]19133
        LevelName = $WorldName
        GameType = [int]1
        allowCommands = [byte]1
        difficulty_settings = [ordered]@{ difficulty = 'peaceful'; hardcore = [byte]0; locked = [byte]0 }
    }
    foreach ($key in $levelTags.Keys) { $data.Add($key, $levelTags[$key]) }
    $data.Add('Version', [ordered]@{ Id = $dataVersion; Name = $ModernWorldVersion; Series = 'main'; Snapshot = [byte]0 })
    Write-NbtFile (Join-Path $Dir 'level.dat') ([ordered]@{ Data = $data })
    $worldData = Join-Path $Dir 'data\minecraft'
    New-Item -ItemType Directory -Path $worldData -Force | Out-Null
    $flatLayers = @([ordered]@{ block = 'minecraft:air'; height = [int]64 }) + $Layers
    $flat = [ordered]@{ biome = 'minecraft:plains'; layers = $flatLayers; features = [byte]0; lakes = [byte]0 }
    $dimensions = [ordered]@{
        'minecraft:overworld' = [ordered]@{
            type = 'minecraft:overworld'
            generator = [ordered]@{ type = 'minecraft:flat'; settings = $flat }
        }
        'minecraft:the_nether' = [ordered]@{
            type = 'minecraft:the_nether'
            generator = [ordered]@{
                type = 'minecraft:noise'
                settings = 'minecraft:nether'
                biome_source = [ordered]@{ type = 'minecraft:multi_noise'; preset = 'minecraft:nether' }
            }
        }
        'minecraft:the_end' = [ordered]@{
            type = 'minecraft:the_end'
            generator = [ordered]@{
                type = 'minecraft:noise'
                settings = 'minecraft:end'
                biome_source = [ordered]@{ type = 'minecraft:the_end' }
            }
        }
    }
    $generation = [ordered]@{ seed = [long]0; generate_structures = [byte]0; bonus_chest = [byte]0; dimensions = $dimensions }
    Write-NbtFile (Join-Path $worldData 'world_gen_settings.dat') ([ordered]@{ DataVersion = $dataVersion; data = $generation })
    $rules = [ordered]@{ 'minecraft:advance_time' = [byte]0; 'minecraft:advance_weather' = [byte]0; 'minecraft:spawn_mobs' = [byte]0; 'minecraft:respawn_radius' = [int]0 }
    Write-NbtFile (Join-Path $worldData 'game_rules.dat') ([ordered]@{ DataVersion = $dataVersion; data = $rules })
    $clock = [ordered]@{ 'minecraft:overworld' = [ordered]@{ total_ticks = [long]6000; paused = [byte]1 } }
    Write-NbtFile (Join-Path $worldData 'world_clocks.dat') ([ordered]@{ DataVersion = [int]4772; data = $clock })
}

function New-TestWorld([string]$Dir) {
    if (Test-Path -LiteralPath $Dir) { Remove-Item -LiteralPath $Dir -Recurse -Force }
    New-Item -ItemType Directory -Path $Dir | Out-Null
    $layers = @(
        [ordered]@{ block = 'minecraft:bedrock'; height = [int]1 },
        [ordered]@{ block = 'minecraft:dirt'; height = [int]2 },
        [ordered]@{ block = 'minecraft:grass_block'; height = [int]1 }
    )
    if ($ModernWorldVersion) {
        New-ModernTestWorld $Dir $layers
        return
    }
    # The legacy fixture uses the 1.15 format so older worktrees can upgrade it.
    $data = [ordered]@{
        DataVersion = [int]2230
        version = [int]19133
        LevelName = $WorldName
        generatorName = 'flat'
        generatorVersion = [int]0
        generatorOptions = [ordered]@{ layers = $layers; biome = 'minecraft:plains'; structures = [ordered]@{ } }
        MapFeatures = [byte]0
        RandomSeed = [long]0
        GameType = [int]1
        allowCommands = [byte]1
        hardcore = [byte]0
        Difficulty = [byte]0
        DifficultyLocked = [byte]0
        initialized = [byte]1
        SpawnX = [int]0
        SpawnY = [int]4
        SpawnZ = [int]0
        Time = [long]6000
        DayTime = [long]6000
        raining = [byte]0
        thundering = [byte]0
        GameRules = [ordered]@{ doDaylightCycle = 'false'; doWeatherCycle = 'false'; doMobSpawning = 'false'; spawnRadius = '0' }
    }
    Write-NbtFile (Join-Path $Dir 'level.dat') ([ordered]@{ Data = $data })
}

# Compiled per run, so every worktree's bundle drives the client through this checkout's MinecraftWindow
function Build-WindowScreen {
    $classes = Join-Path $RunDir 'classes'
    $javacLog = Join-Path $RunDir 'javac.log'
    $source = Join-Path $PSScriptRoot 'MinecraftWindow.java'
    $javacArgs = @('-nowarn', '--release', '11', '-cp', (Get-Quoted $SikuliJar), '-d', (Get-Quoted $classes), (Get-Quoted $source))
    $compiler = Start-Process -FilePath $Javac -ArgumentList $javacArgs -WindowStyle Hidden -Wait -PassThru -RedirectStandardError $javacLog
    if ($compiler.ExitCode -ne 0) {
        throw "javac exited with $($compiler.ExitCode): $(@(Get-Content -LiteralPath $javacLog | Where-Object { $_ -notlike 'Picked up*' }) -join ' ')"
    }
    $classes
}

function Copy-Bundle {
    $staged = Join-Path $RunDir "$BundleName.sikuli"
    Copy-Item -LiteralPath $BundleDir -Destination $staged -Recurse
    $wav = Join-Path (Split-Path $BundleDir) 'success.wav'
    if (Test-Path -LiteralPath $wav) { Copy-Item -LiteralPath $wav -Destination $RunDir }
    $py = Join-Path $staged "$BundleName.py"
    $text = [IO.File]::ReadAllText($py)
    $Status.craftingHandoffs = [regex]::Matches($text, $CraftingPrompt).Count
    $text = [regex]::Replace($text, $CraftingPrompt, '${1}' + $CraftingHandoff)
    $newline = if ($text.Contains("`r`n")) { "`r`n" } else { "`n" }
    $bootstrap = [regex]::Match($text, $AppBootstrap)
    if (-not $bootstrap.Success) { throw 'The bundle never calls switchApp("Minecraft")' }
    $prelude = ($WindowPrelude -f (Build-WindowScreen)) -replace '\r?\n', $newline
    $text = $text.Substring(0, $bootstrap.Index) + $prelude + $text.Substring($bootstrap.Index).Replace('switchApp("Minecraft")', 'useMinecraftWindow()')
    if ($TestNames.Count) {
        $available = @([regex]::Matches($text, $TopLevelTest) | ForEach-Object { $_.Groups[2].Value })
        $unknown = @($TestNames | Where-Object { $available -notcontains $_ })
        if ($unknown.Count) { throw "Unknown tests $($unknown -join ', '); the bundle calls $($available -join ', ')" }
        $text = [regex]::Replace($text, $TopLevelTest, {
            param($m)
            if ($TestNames -contains $m.Groups[2].Value) { $m.Groups[1].Value } else { '# ' + $m.Groups[1].Value }
        })
    }
    Write-Utf8 $py ($text.TrimEnd() + $newline + "print(`"$PassMarker`")" + $newline)
    $staged
}

function Get-Tail([string]$Path, [int]$Count) {
    if (Test-Path -LiteralPath $Path) { @(Get-Content -LiteralPath $Path -Tail $Count) } else { @() }
}

function Read-SikuliFailure([string]$LogPath, [string]$ScriptPath) {
    $lines = @(Get-Content -LiteralPath $LogPath)
    $start = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i] -like '`[error`] script `[*') { $start = $i; break }
    }
    if ($start -lt 0) { return }
    $detail = @($lines[$start..($lines.Count - 1)] | Where-Object { $_.Trim() } | Select-Object -First 40)
    $Status.errorDetail = $detail
    $frames = New-Object Collections.Generic.List[object]
    foreach ($line in $detail) {
        if ($line -match '^\s*(\d+): \S+ \(\s*(\S+) \)') { $frames.Add(@([int]$Matches[1], $Matches[2])) }
    }
    if ($frames.Count -eq 0) {
        foreach ($line in $detail) {
            if ($line -match ('^\s*File ".*' + [regex]::Escape("$BundleName.py") + '", line (\d+), in (\S+)')) { $frames.Insert(0, @([int]$Matches[1], $Matches[2])) }
        }
    }
    $frame = $frames | Where-Object { $_[1] -ne 'testAssert' } | Select-Object -First 1
    if (-not $frame -and $detail[0] -match 'in line (\d+)') { $frame = @([int]$Matches[1], '') }
    $message = if ($detail.Count -gt 1 -and $detail[1] -notlike '*Traceback*') { $detail[1] -replace '^\[error\] ', '' } else { $detail[-1] }
    if ($frame) {
        $Status.errorLine = $frame[0]
        $Status.errorSource = ([IO.File]::ReadAllLines($ScriptPath)[$frame[0] - 1]).Trim()
        $message = "$message at line $($frame[0]): $($Status.errorSource)"
    }
    $message
}

# Captures the client area through DWM, so it shows the game even while other windows cover it
function Save-Screenshot([string]$Path) {
    Add-Type -AssemblyName System.Drawing
    $hwnd = $Client.MainWindowHandle
    $box = [SikuliWin32]::ClientBox($hwnd)
    $bitmap = New-Object Drawing.Bitmap $box[4], $box[5]
    $graphics = [Drawing.Graphics]::FromImage($bitmap)
    $hdc = $graphics.GetHdc()
    try { $null = [SikuliWin32]::PrintWindow($hwnd, $hdc, 2) } finally { $graphics.ReleaseHdc($hdc); $graphics.Dispose() }
    $area = New-Object Drawing.Rectangle $box[0], $box[1], $box[2], $box[3]
    $clientImage = $bitmap.Clone($area, [Drawing.Imaging.PixelFormat]::Format24bppRgb)
    try { $clientImage.Save($Path, [Drawing.Imaging.ImageFormat]::Png) } finally { $clientImage.Dispose(); $bitmap.Dispose() }
}

# Keeps GLFW from holding the real cursor; moving its focus away also leaves Minecraft unfocused until Set-ClientFocus runs
function Protect-Desktop([IntPtr]$Hwnd) {
    $grabbed = [SikuliWin32]::IsMouseGrabbed($Hwnd)
    if ($grabbed) { [SikuliWin32]::ReleaseCursor() }
    if (-not $SdlClient -and ($grabbed -or [SikuliWin32]::IsGlfwFocused($Hwnd))) {
        if (-not [SikuliWin32]::Unfocus($Hwnd)) { throw 'Could not move GLFW focus off the client, so it would grab the cursor' }
        Write-Log "moved GLFW focus off the client (cursor was grabbed: $grabbed)"
    }
    if ([SikuliWin32]::Unminimize($Hwnd)) { Write-Log 'restored the minimized client' }
}

function Protect-Clients {
    foreach ($process in @($Peer, $Client)) {
        if ($process) { Protect-Desktop $process.MainWindowHandle }
    }
}

function Wait-Client([int]$Milliseconds, [string]$Doing) {
    $until = (Get-Date).AddMilliseconds($Milliseconds)
    while ((Get-Date) -lt $until) {
        Assert-Alive $Doing
        Protect-Clients
        Update-Heartbeat
        Start-Sleep -Milliseconds 100
    }
}

# Tells Minecraft it is focused while the chat screen has the mouse released, the one state where WM_SETFOCUS cannot make GLFW grab it
function Set-ClientFocus([IntPtr]$Hwnd) {
    [SikuliWin32]::PostKey($Hwnd, 0x14)
    Wait-Client 1000 'while opening the chat'
    [SikuliWin32]::PostFocus($Hwnd)
    Wait-Client 300 'while focusing the client'
    [SikuliWin32]::PostKey($Hwnd, 0x01)
    Wait-Client 700 'while closing the chat'
}

function Close-Client($Process) {
    if ($Process -and -not $Process.HasExited) {
        $null = $Process.CloseMainWindow()
        if (-not $Process.WaitForExit(30000)) { Stop-Process -Id $Process.Id -Force -ErrorAction SilentlyContinue }
    }
}

# A build whose game never started is killed at once; killing the gradle client also makes its daemon stop the game
function Stop-Gradle($Process, [bool]$Started) {
    if ($Process -and -not $Process.WaitForExit($(if ($Started) { 30000 } else { 0 }))) {
        Write-Log "killing the gradle process tree of $($Process.Id)"
        & taskkill.exe /T /F /PID $Process.Id 2>&1 | Out-Null
    }
}

function Stop-Run {
    if ($Sikuli -and -not $Sikuli.HasExited) { Stop-Process -Id $Sikuli.Id -Force -ErrorAction SilentlyContinue }
    if ($Gradle -and -not $Client) { $script:Client = Find-Client $TesterName }
    if ($PeerGradle -and -not $Peer) { $script:Peer = Find-Client $PeerName }
    Write-Log 'closing Minecraft'
    Close-Client $Client
    Close-Client $Peer
    if ($Rcon) {
        # The server may close the connection before it answers
        try { $null = Invoke-Rcon 'stop' } catch { }
        $Rcon.Tcp.Dispose()
    }
    Stop-Gradle $Gradle ([bool]$Client)
    Stop-Gradle $PeerGradle ([bool]$Peer)
    Stop-Gradle $ServerGradle ([bool]$Rcon)
}

try {
    Save-Status
    Write-Log "supervising $Mod in $Worktree"

    Set-Phase 'preflight'
    Enter-Lock
    if (-not (Test-Path -LiteralPath $SikuliJar)) { throw "SikuliX jar not found: $SikuliJar" }
    $others = @(Get-MinecraftWindows | ForEach-Object { "$($_.ProcessName) $($_.Id): $($_.MainWindowTitle)" })
    if ($others.Count) { throw "Close windows with Minecraft in the title first: $($others -join '; ')" }

    Set-Phase 'world'
    foreach ($dir in @('run', $PeerRunDir)) {
        $gameDir = Join-Path $ModuleDir $dir
        New-Item -ItemType Directory -Path $gameDir -Force | Out-Null
        Set-TestOptions (Join-Path $gameDir 'options.txt')
    }
    $ServerPort, $RconPort = Get-FreePorts 2
    New-ServerDir (Join-Path $ModuleDir $ServerRunDir)
    $staged = Copy-Bundle
    Write-Log "staged $staged with $($Status.craftingHandoffs) crafting handoff(s)"

    Set-Phase 'server'
    $runDirInit = '--init-script ' + (Get-Quoted (Join-Path $PSScriptRoot 'run-dir.init.gradle'))
    $ServerGradle = Start-Gradle "$runDirInit -PsikuliRunDir=$ServerRunDir runServer" $Status.logs.server
    $deadline = (Get-Date).AddSeconds($StartupTimeoutSec)
    # RCON opens once the world has loaded
    while (-not $Rcon) {
        Assert-Alive 'during startup'
        if ((Get-Date) -gt $deadline) { throw "The server did not start within $StartupTimeoutSec s" }
        Update-Heartbeat
        Start-Sleep -Seconds 1
        try { Connect-Rcon } catch { }
    }
    Write-Log "server listening on 127.0.0.1:$ServerPort"

    Set-Phase 'launch'
    $userWindow = [SikuliWin32]::GetForegroundWindow()
    $sdlInit = ''
    if ($UseSdlInput) {
        $env:SIKULI_SDL_INPUT_DIR = Join-Path $PSScriptRoot 'sdl-input'
        $sdlInit = '--init-script ' + (Get-Quoted (Join-Path $env:SIKULI_SDL_INPUT_DIR 'build.init.gradle'))
    }
    $clientArgs = "$sdlInit $runDirInit -PsikuliPort=$ServerPort runClient"
    $PeerGradle = Start-Gradle "$clientArgs -PsikuliRunDir=$PeerRunDir -PsikuliPlayer=$PeerName" $Status.logs.peer
    $deadline = (Get-Date).AddSeconds($StartupTimeoutSec)
    $offline = @($PeerName, $TesterName)
    while ($offline.Count -or -not $Client -or -not $Peer) {
        Assert-Alive 'during startup'
        # Concurrent builds of one project could run the same task at once, so the tester's waits until the peer's is launching
        if (-not $Gradle -and (Select-String -LiteralPath $Status.logs.peer -Pattern '^> Task :runClient' -Quiet -ErrorAction SilentlyContinue)) {
            $Gradle = Start-Gradle "$clientArgs -PsikuliRunDir=run -PsikuliPlayer=$TesterName" $Status.logs.client
        }
        if (-not $Peer) {
            $Peer = Find-Client $PeerName
            if ($Peer) {
                $null = $Peer.Handle
                $Status.peerPid = $Peer.Id
                $SdlClient = [SikuliWin32]::IsSdlWindow($Peer.MainWindowHandle)
                [SikuliWin32]::Offset($Peer.MainWindowHandle, 64, 64)
                [SikuliWin32]::SendToBack($Peer.MainWindowHandle)
                Write-Log "peer window '$($Peer.MainWindowTitle)' pid $($Peer.Id)"
            }
        }
        if ($Gradle -and -not $Client) {
            $Client = Find-Client $TesterName
            if ($Client) {
                $null = $Client.Handle
                $Status.clientPid = $Client.Id
                $SdlClient = [SikuliWin32]::IsSdlWindow($Client.MainWindowHandle)
                [SikuliWin32]::SendToBack($Client.MainWindowHandle)
                Write-Log "client window '$($Client.MainWindowTitle)' pid $($Client.Id)"
            }
        }
        foreach ($process in @($Peer, $Client)) {
            if ($process -and $userWindow -ne [IntPtr]::Zero -and [SikuliWin32]::GetForegroundWindow() -eq $process.MainWindowHandle) {
                Write-Log "client $($process.Id) took the foreground, handed it back: $([SikuliWin32]::Focus($userWindow))"
            }
        }
        Protect-Clients
        if ((Get-Date) -gt $deadline) { throw "$($offline -join ' and ') did not join within $StartupTimeoutSec s" }
        Update-Heartbeat
        Start-Sleep -Milliseconds 500
        $offline = @(Get-OfflinePlayers)
    }
    Write-Log "rcon: $(Invoke-Rcon "op $TesterName")"
    Write-Log "rcon: $(Invoke-Rcon $PeerPlacement)"

    Set-Phase 'hud'
    $hwnd = $Client.MainWindowHandle
    # Also outlasts the 5 s toast that every join to an offline-mode server shows
    Wait-Client ($HudSettleSec * 1000) 'while loading the world'
    $size = [SikuliWin32]::ClientSize($hwnd)
    if ($size[0] -ne $ClientSize[0] -or $size[1] -ne $ClientSize[1]) {
        throw "Client area is $($size[0])x$($size[1]), the bundles are calibrated for $($ClientSize[0])x$($ClientSize[1])"
    }
    if (-not $UseSdlInput) { Set-ClientFocus $hwnd }
    Assert-Online 'while loading the world'

    Set-Phase 'test'
    $env:SIKULI_MC_HWND = [string]$hwnd.ToInt64()
    $env:SIKULI_SDL_INPUT = if ($UseSdlInput) { '1' } else { '0' }
    $sikuliArgs = @('-jar', (Get-Quoted $SikuliJar), '-r', (Get-Quoted $staged))
    $Sikuli = Start-Process -FilePath $Java -ArgumentList $sikuliArgs -WorkingDirectory $RunDir -WindowStyle Hidden -PassThru `
            -RedirectStandardOutput $Status.logs.sikuli -RedirectStandardError $Status.logs.sikuliErr
    $null = $Sikuli.Handle
    $deadline = (Get-Date).AddSeconds($TestTimeoutSec)
    while (-not $Sikuli.HasExited) {
        Assert-Alive 'during the test'
        Protect-Clients
        if ((Get-Date) -gt $deadline) { throw "Test did not finish within $TestTimeoutSec s" }
        Update-Heartbeat
        Start-Sleep -Milliseconds 250
    }
    $Status.sikuliExitCode = $Sikuli.ExitCode
    $Status.passMarker = (Get-Content -LiteralPath $Status.logs.sikuli -Raw) -match "(?m)^$PassMarker\s*$"
    if ($Status.sikuliExitCode -ne 0 -or -not $Status.passMarker) {
        $reason = Read-SikuliFailure $Status.logs.sikuli (Join-Path $staged "$BundleName.py")
        if (-not $reason) { $reason = "SikuliX exited with $($Status.sikuliExitCode), pass marker found: $($Status.passMarker)" }
        throw $reason
    }
    Assert-Alive 'during the test'
    Assert-Connected
    Assert-Online 'during the test'
    $Status.state = 'passed'
    $Status.phase = 'done'
} catch {
    $Status.state = 'failed'
    $Status.error = $_.Exception.Message
    Write-Log "failed in phase $($Status.phase): $($Status.error)"
    $Status.clientLogTail = @(Get-Tail $Status.logs.client 30)
    $Status.peerLogTail = @(Get-Tail $Status.logs.peer 30)
    $Status.serverLogTail = @(Get-Tail $Status.logs.server 30)
    if ($Client -and -not $Client.HasExited) {
        try {
            $shot = Join-Path $RunDir 'failure.png'
            Save-Screenshot $shot
            $Status.screenshot = $shot
        } catch {
            Write-Log "screenshot failed: $($_.Exception.Message)"
        }
    }
} finally {
    try { Stop-Run } catch { Write-Log "cleanup failed: $($_.Exception.Message)" }
    if ($Status.state -ne 'passed') { $Status.state = 'failed' }
    if ($HoldsLock) { Remove-Item -LiteralPath $LockPath -Force -ErrorAction SilentlyContinue }
    $Status.finishedAt = (Get-Date).ToString('o')
    Write-Log "finished: $($Status.state)"
    Save-Status
}
