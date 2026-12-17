using System.Collections.ObjectModel;
using System.ComponentModel;
using System.IO;
using System.Runtime.CompilerServices;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using AuraCast.Audio;
using AuraCast.Control;
using AuraCast.Core;
using AuraCast.Media;
using AuraCast.Models;
using AuraCast.Transport;
using QRCoder;

namespace AuraCast.Desktop.ViewModels;

public enum DesktopPage
{
    Home,
    ConnectDevice,
    LiveMirroring,
    DeviceManager,
    RecordingLibrary,
    Settings,
    Diagnostics,
    About
}

public sealed class MainViewModel : INotifyPropertyChanged, IDisposable
{
    private readonly SettingsStore _store;
    private readonly WindowsDpapiProtector _protector = new();
    private readonly SessionStateMachine _stateMachine = new();
    private readonly WindowsAudioRenderer _audioRenderer = new();
    private readonly WebRtcPeerReceiver _peerReceiver = new();
    private readonly RemoteControlDispatcher _controlDispatcher;
    private readonly CancellationTokenSource _appCts = new();

    private WifiSignalingServer? _wifiServer;
    private UsbAdbTunnelManager? _usbManager;
    private ITransportAdapter? _activeTransport;
    private WriteableBitmap? _videoFrameBitmap;

    private DesktopPage _currentPage = DesktopPage.Home;
    private string _statusText = "Ready — Listening for paired phone";
    private string _pairingPin = string.Empty;
    private string _pairingHostIp = string.Empty;
    private string _pairingUri = string.Empty;
    private ImageSource? _pairingQrImage;
    private TelemetryStats _telemetry = new();
    private AudioCaptureState _audioState = AudioCaptureState.IDLE;
    private float _volume = 0.9f;
    private bool _isMuted;
    private bool _alwaysOnTop;
    private bool _isFullscreen;
    private bool _showControlOverlay = true;
    private bool _localNetworkOnly = true;
    private bool _clipboardConsent;
    private bool _isDarkTheme = true;
    private double _viewerZoom = 1.0;
    private string _selectedAudioDeviceId = string.Empty;
    private QualityPreset _selectedPreset = QualityPreset.BALANCED;

    public ObservableCollection<PairedPhoneRecord> PairedPhones { get; } = new();
    public ObservableCollection<AdbDeviceInfo> AdbDevices { get; } = new();
    public ObservableCollection<AudioDeviceOption> AudioDevices { get; } = new();
    public ObservableCollection<RecordingEntry> Recordings { get; } = new();
    public ObservableCollection<string> DiagnosticLogs { get; } = new();

    public event PropertyChangedEventHandler? PropertyChanged;

    public MainViewModel()
    {
        var appData = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "AuraCast");
        _store = new SettingsStore(Path.Combine(appData, "auracast.db"));
        _controlDispatcher = new RemoteControlDispatcher(_peerReceiver);

        WireMediaCallbacks();
        LoadSavedState();
        RefreshAudioDevices();
        StartWifiPairingServer();
    }

    public DesktopPage CurrentPage
    {
        get => _currentPage;
        set { _currentPage = value; OnPropertyChanged(); }
    }

    public string StatusText { get => _statusText; set { _statusText = value; OnPropertyChanged(); } }
    public string PairingPin { get => _pairingPin; set { _pairingPin = value; OnPropertyChanged(); } }
    public string PairingHostIp { get => _pairingHostIp; set { _pairingHostIp = value; OnPropertyChanged(); } }
    public string PairingUri { get => _pairingUri; set { _pairingUri = value; OnPropertyChanged(); } }
    public ImageSource? PairingQrImage { get => _pairingQrImage; set { _pairingQrImage = value; OnPropertyChanged(); } }
    public TelemetryStats Telemetry { get => _telemetry; set { _telemetry = value; OnPropertyChanged(); } }
    public AudioCaptureState AudioState { get => _audioState; set { _audioState = value; OnPropertyChanged(); } }
    public WriteableBitmap? VideoFrameBitmap { get => _videoFrameBitmap; set { _videoFrameBitmap = value; OnPropertyChanged(); } }

    public float Volume
    {
        get => _volume;
        set { _volume = Math.Clamp(value, 0f, 1f); _audioRenderer.SetVolume(_volume); OnPropertyChanged(); }
    }

    public bool IsMuted
    {
        get => _isMuted;
        set { _isMuted = value; _audioRenderer.SetMuted(_isMuted); OnPropertyChanged(); }
    }

    public bool AlwaysOnTop { get => _alwaysOnTop; set { _alwaysOnTop = value; OnPropertyChanged(); } }
    public bool IsFullscreen { get => _isFullscreen; set { _isFullscreen = value; OnPropertyChanged(); } }
    public bool ShowControlOverlay { get => _showControlOverlay; set { _showControlOverlay = value; OnPropertyChanged(); } }
    public bool LocalNetworkOnly { get => _localNetworkOnly; set { _localNetworkOnly = value; OnPropertyChanged(); } }

    public bool ClipboardConsent
    {
        get => _clipboardConsent;
        set
        {
            _clipboardConsent = value;
            _controlDispatcher.ClipboardSyncConsented = value;
            _store.SetPreference("clipboard_consent", value.ToString());
            OnPropertyChanged();
        }
    }

    public bool IsDarkTheme
    {
        get => _isDarkTheme;
        set { _isDarkTheme = value; OnPropertyChanged(); }
    }

    public double ViewerZoom { get => _viewerZoom; set { _viewerZoom = Math.Clamp(value, 0.5, 3.0); OnPropertyChanged(); } }

    public QualityPreset SelectedPreset
    {
        get => _selectedPreset;
        set
        {
            _selectedPreset = value;
            OnPropertyChanged();
            _ = PushQualityUpdateAsync(value);
        }
    }

    public string SelectedAudioDeviceId
    {
        get => _selectedAudioDeviceId;
        set
        {
            _selectedAudioDeviceId = value;
            OnPropertyChanged();
            _audioRenderer.Start(value);
        }
    }

    public RemoteControlDispatcher Control => _controlDispatcher;

    private void WireMediaCallbacks()
    {
        _peerReceiver.LocalIceCandidateGenerated += candidate =>
        {
            _ = _activeTransport?.SendAsync(
                new SignalingEnvelope(SignalingType.ICE_CANDIDATE, IceCandidate: candidate),
                _appCts.Token);
        };
        _peerReceiver.AudioPacketReceived += packet =>
        {
            _audioRenderer.PushAudioDataChannelFrame(packet);
        };
        _peerReceiver.IceStateChanged += state =>
        {
            AppendLog($"WebRTC ICE state: {state}");
        };
        _peerReceiver.RawVideoFrameReceived += (w, h, bgra) =>
        {
            Application.Current?.Dispatcher.InvokeAsync(() =>
            {
                if (_videoFrameBitmap is null || _videoFrameBitmap.PixelWidth != w || _videoFrameBitmap.PixelHeight != h)
                {
                    _videoFrameBitmap = new WriteableBitmap(w, h, 96, 96, PixelFormats.Bgra32, null);
                    OnPropertyChanged(nameof(VideoFrameBitmap));
                }
                _videoFrameBitmap.WritePixels(new Int32Rect(0, 0, w, h), bgra, w * 4, 0);
            });
        };
    }

    public void StartWifiPairingServer()
    {
        var serverId = _store.GetPreference("server_id") ?? Guid.NewGuid().ToString("N")[..12];
        _store.SetPreference("server_id", serverId);
        var secret = PairingCrypto.GenerateSecretBase64();
        var pin = PairingCrypto.GenerateSixDigitPin();
        var hostIp = WifiSignalingServer.GetPrimaryLanIpv4() ?? "127.0.0.1";

        PairingPin = pin;
        PairingHostIp = hostIp;
        PairingUri = PairingCrypto.BuildPairingUri(serverId, Environment.MachineName, hostIp, 48290, secret, pin);
        PairingQrImage = GenerateQrBitmap(PairingUri);

        _ = _wifiServer?.DisposeAsync();
        _wifiServer = new WifiSignalingServer(48290, serverId, Environment.MachineName, secret);
        _wifiServer.ClientAuthenticated += (deviceId, token) =>
        {
            _controlDispatcher.SetSessionToken(token);
            _stateMachine.TransitionTo(ConnectionLifecycleState.Negotiating);
            Application.Current?.Dispatcher.Invoke(() =>
            {
                StatusText = $"Authenticated {deviceId} — Negotiating WebRTC";
                CurrentPage = DesktopPage.LiveMirroring;
                _audioRenderer.Start(_selectedAudioDeviceId);
            });
        };
        _wifiServer.EnvelopeReceived += env => _ = HandleSignalingEnvelopeAsync(env);
        _wifiServer.Disconnected += reason =>
        {
            Application.Current?.Dispatcher.Invoke(() => StatusText = $"Disconnected: {reason}");
        };
        _activeTransport = _wifiServer;
        _ = _wifiServer.StartAsync(_appCts.Token);
        AppendLog($"Wi-Fi signaling server listening on {hostIp}:48290");
    }

    public async Task RefreshUsbDevicesAsync()
    {
        _usbManager ??= new UsbAdbTunnelManager();
        try
        {
            var found = await _usbManager.ListDevicesAsync(_appCts.Token);
            Application.Current?.Dispatcher.Invoke(() =>
            {
                AdbDevices.Clear();
                foreach (var d in found) AdbDevices.Add(d);
            });
        }
        catch (Exception ex)
        {
            AppendLog($"ADB scan error: {ex.Message}");
        }
    }

    public async Task ConnectUsbDeviceAsync(AdbDeviceInfo device)
    {
        _usbManager ??= new UsbAdbTunnelManager();
        var ok = await _usbManager.EstablishPortForwardAsync(device.Serial, _appCts.Token);
        if (!ok)
        {
            StatusText = "USB ADB forwarding failed — verify USB Debugging authorization on phone.";
            return;
        }
        _usbManager.EnvelopeReceived += env => _ = HandleSignalingEnvelopeAsync(env);
        _activeTransport = _usbManager;
        await _usbManager.StartAsync(_appCts.Token);
        StatusText = $"USB tunnel connected to {device.Model}";
        CurrentPage = DesktopPage.LiveMirroring;
    }

    private async Task HandleSignalingEnvelopeAsync(SignalingEnvelope env)
    {
        switch (env.Type)
        {
            case SignalingType.SDP_OFFER when env.Sdp is not null:
                var answer = await _peerReceiver.HandleOfferAndCreateAnswerAsync(env.Sdp, LocalNetworkOnly);
                if (_activeTransport is not null)
                {
                    await _activeTransport.SendAsync(new SignalingEnvelope(SignalingType.SDP_ANSWER, Sdp: answer), _appCts.Token);
                }
                _stateMachine.TransitionTo(ConnectionLifecycleState.Streaming);
                Application.Current?.Dispatcher.Invoke(() => StatusText = "Live Mirroring Active");
                break;

            case SignalingType.ICE_CANDIDATE when env.IceCandidate is not null:
                _peerReceiver.AddRemoteIceCandidate(env.IceCandidate);
                break;

            case SignalingType.TELEMETRY when env.Telemetry is not null:
                Application.Current?.Dispatcher.Invoke(() => Telemetry = env.Telemetry);
                break;

            case SignalingType.AUDIO_STATUS when env.AudioStatus is not null:
                Application.Current?.Dispatcher.Invoke(() => AudioState = env.AudioStatus.State);
                break;
        }
    }

    private async Task PushQualityUpdateAsync(QualityPreset preset)
    {
        if (_activeTransport is null || !_activeTransport.IsConnected) return;
        var cfg = preset switch
        {
            QualityPreset.BATTERY_SAVER => new StreamConfig(preset, 1280, 720, 30, 2500),
            QualityPreset.SMOOTH => new StreamConfig(preset, 1920, 1080, 60, 9000),
            QualityPreset.QUALITY => new StreamConfig(preset, 2560, 1440, 60, 15000),
            _ => new StreamConfig(QualityPreset.BALANCED, 1920, 1080, 30, 6000)
        };
        await _activeTransport.SendAsync(new SignalingEnvelope(SignalingType.STREAM_CONFIG, StreamConfig: cfg), _appCts.Token);
    }

    public void CaptureScreenshot()
    {
        if (_videoFrameBitmap is null) return;
        var folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyPictures), "AuraCast");
        Directory.CreateDirectory(folder);
        var path = Path.Combine(folder, $"AuraCast_{DateTime.Now:yyyyMMdd_HHmmss}.png");
        using var fs = File.Create(path);
        var encoder = new PngBitmapEncoder();
        encoder.Frames.Add(BitmapFrame.Create(_videoFrameBitmap));
        encoder.Save(fs);
        Recordings.Insert(0, new RecordingEntry(Path.GetFileName(path), path, "Screenshot", new FileInfo(path).Length, DateTimeOffset.Now));
        AppendLog($"Saved screenshot: {path}");
    }

    public void ForgetPhone(string deviceId)
    {
        _store.DeletePairedPhone(deviceId);
        LoadSavedState();
    }

    public void ResetAllSettings()
    {
        _store.ResetAll();
        LoadSavedState();
        AppendLog("All paired devices and preferences reset.");
    }

    public void RefreshAudioDevices()
    {
        AudioDevices.Clear();
        foreach (var d in _audioRenderer.EnumerateOutputDevices())
        {
            AudioDevices.Add(d);
        }
        if (AudioDevices.Count > 0 && string.IsNullOrEmpty(_selectedAudioDeviceId))
        {
            _selectedAudioDeviceId = AudioDevices[0].Id;
        }
    }

    private void LoadSavedState()
    {
        PairedPhones.Clear();
        foreach (var p in _store.GetPairedPhones()) PairedPhones.Add(p);
        _clipboardConsent = bool.TryParse(_store.GetPreference("clipboard_consent"), out var c) && c;
        _controlDispatcher.ClipboardSyncConsented = _clipboardConsent;
    }

    private static ImageSource GenerateQrBitmap(string content)
    {
        using var gen = new QRCodeGenerator();
        using var data = gen.CreateQrCode(content, QRCodeGenerator.ECCLevel.Q);
        var pngBytes = new PngByteQRCode(data).GetGraphic(10);
        using var ms = new MemoryStream(pngBytes);
        var img = new BitmapImage();
        img.BeginInit();
        img.CacheOption = BitmapCacheOption.OnLoad;
        img.StreamSource = ms;
        img.EndInit();
        img.Freeze();
        return img;
    }

    private void AppendLog(string msg)
    {
        Application.Current?.Dispatcher.InvokeAsync(() =>
        {
            DiagnosticLogs.Insert(0, $"[{DateTime.Now:HH:mm:ss}] {msg}");
        });
    }

    private void OnPropertyChanged([CallerMemberName] string? name = null) =>
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));

    public void Dispose()
    {
        _appCts.Cancel();
        _audioRenderer.Dispose();
        _peerReceiver.Dispose();
        _store.Dispose();
    }
}
