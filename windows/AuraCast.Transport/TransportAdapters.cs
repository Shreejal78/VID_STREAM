using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Net.WebSockets;
using System.Text;
using AuraCast.Core;
using AuraCast.Models;

namespace AuraCast.Transport;

public interface ITransportAdapter : IAsyncDisposable
{
    TransportMode Mode { get; }
    bool IsConnected { get; }
    event Action<SignalingEnvelope>? EnvelopeReceived;
    event Action<string>? Disconnected;
    Task StartAsync(CancellationToken ct);
    Task SendAsync(SignalingEnvelope envelope, CancellationToken ct);
}

public sealed class WifiSignalingServer : ITransportAdapter
{
    private readonly int _port;
    private readonly string _serverId;
    private readonly string _serverName;
    private readonly string _pairingSecretBase64;
    private HttpListener? _listener;
    private WebSocket? _activeSocket;
    private CancellationTokenSource? _cts;

    public TransportMode Mode => TransportMode.WIFI;
    public bool IsConnected => _activeSocket?.State == WebSocketState.Open;

    public event Action<SignalingEnvelope>? EnvelopeReceived;
    public event Action<string>? Disconnected;
    public event Action<string, string>? ClientAuthenticated;

    public WifiSignalingServer(int port, string serverId, string serverName, string pairingSecretBase64)
    {
        _port = port;
        _serverId = serverId;
        _serverName = serverName;
        _pairingSecretBase64 = pairingSecretBase64;
    }

    public Task StartAsync(CancellationToken ct)
    {
        _cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        _listener = new HttpListener();
        _listener.Prefixes.Add($"http://+:{_port}/ws/");
        _listener.Start();
        _ = Task.Run(() => AcceptLoopAsync(_cts.Token), _cts.Token);
        return Task.CompletedTask;
    }

    private async Task AcceptLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested && _listener is { IsListening: true })
        {
            HttpListenerContext ctx;
            try
            {
                ctx = await _listener.GetContextAsync().ConfigureAwait(false);
            }
            catch
            {
                break;
            }

            if (!ctx.Request.IsWebSocketRequest)
            {
                ctx.Response.StatusCode = 400;
                ctx.Response.Close();
                continue;
            }

            var wsCtx = await ctx.AcceptWebSocketAsync(null).ConfigureAwait(false);
            _activeSocket = wsCtx.WebSocket;
            await HandleClientAsync(wsCtx.WebSocket, ct).ConfigureAwait(false);
        }
    }

    private async Task HandleClientAsync(WebSocket ws, CancellationToken ct)
    {
        var serverNonce = PairingCrypto.GenerateNonceBase64();
        var authenticated = false;
        await SendToSocketAsync(ws, new SignalingEnvelope(
            Type: SignalingType.AUTH_CHALLENGE,
            AuthChallenge: new AuthChallenge(_serverId, _serverName, serverNonce)
        ), ct).ConfigureAwait(false);

        var buffer = new byte[64 * 1024];
        try
        {
            while (ws.State == WebSocketState.Open && !ct.IsCancellationRequested)
            {
                var result = await ws.ReceiveAsync(buffer, ct).ConfigureAwait(false);
                if (result.MessageType == WebSocketMessageType.Close) break;
                var json = Encoding.UTF8.GetString(buffer, 0, result.Count);
                var env = SignalingEnvelope.Decode(json);
                if (env is null) continue;

                if (!authenticated)
                {
                    if (env.Type == SignalingType.AUTH_RESPONSE && env.AuthResponse is { } resp)
                    {
                        var valid = PairingCrypto.VerifyHmacProof(
                            _pairingSecretBase64,
                            serverNonce,
                            resp.ClientNonce,
                            resp.DeviceId,
                            resp.HmacProof);
                        if (valid)
                        {
                            authenticated = true;
                            var token = PairingCrypto.GenerateNonceBase64(24);
                            await SendToSocketAsync(ws, new SignalingEnvelope(
                                Type: SignalingType.AUTH_VERIFIED,
                                AuthVerified: new AuthVerified(true, token)
                            ), ct).ConfigureAwait(false);
                            ClientAuthenticated?.Invoke(resp.DeviceId, token);
                        }
                        else
                        {
                            await SendToSocketAsync(ws, new SignalingEnvelope(
                                Type: SignalingType.AUTH_VERIFIED,
                                AuthVerified: new AuthVerified(false, null, "Invalid pairing proof")
                            ), ct).ConfigureAwait(false);
                            break;
                        }
                    }
                    continue;
                }

                if (env.Type == SignalingType.PING)
                {
                    await SendToSocketAsync(ws, new SignalingEnvelope(SignalingType.PONG), ct).ConfigureAwait(false);
                }
                else
                {
                    EnvelopeReceived?.Invoke(env);
                }
            }
        }
        catch (Exception ex)
        {
            Disconnected?.Invoke(ex.Message);
        }
        finally
        {
            Disconnected?.Invoke("Phone disconnected");
        }
    }

    public Task SendAsync(SignalingEnvelope envelope, CancellationToken ct) =>
        _activeSocket is { State: WebSocketState.Open } ws
            ? SendToSocketAsync(ws, envelope, ct)
            : Task.CompletedTask;

    private static Task SendToSocketAsync(WebSocket ws, SignalingEnvelope env, CancellationToken ct)
    {
        var bytes = Encoding.UTF8.GetBytes(env.Encode());
        return ws.SendAsync(bytes, WebSocketMessageType.Text, true, ct);
    }

    public static string? GetPrimaryLanIpv4()
    {
        return Dns.GetHostEntry(Dns.GetHostName()).AddressList
            .FirstOrDefault(a => a.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(a))
            ?.ToString();
    }

    public ValueTask DisposeAsync()
    {
        _cts?.Cancel();
        _activeSocket?.Dispose();
        _listener?.Close();
        return ValueTask.CompletedTask;
    }
}

public sealed class UsbAdbTunnelManager : ITransportAdapter
{
    private readonly string _adbExecutablePath;
    private readonly int _localPort;
    private readonly int _remotePort;
    private ClientWebSocket? _clientSocket;
    private CancellationTokenSource? _cts;

    public TransportMode Mode => TransportMode.USB;
    public bool IsConnected => _clientSocket?.State == WebSocketState.Open;

    public event Action<SignalingEnvelope>? EnvelopeReceived;
    public event Action<string>? Disconnected;

    public UsbAdbTunnelManager(string adbExecutablePath = "adb", int localPort = 48291, int remotePort = 48291)
    {
        _adbExecutablePath = adbExecutablePath;
        _localPort = localPort;
        _remotePort = remotePort;
    }

    public async Task<IReadOnlyList<AdbDeviceInfo>> ListDevicesAsync(CancellationToken ct)
    {
        var output = await RunAdbCommandAsync("devices -l", ct).ConfigureAwait(false);
        var result = new List<AdbDeviceInfo>();
        foreach (var line in output.Split('\n', StringSplitOptions.RemoveEmptyEntries))
        {
            if (line.StartsWith("List of devices", StringComparison.OrdinalIgnoreCase)) continue;
            var parts = line.Trim().Split(' ', StringSplitOptions.RemoveEmptyEntries);
            if (parts.Length < 2) continue;
            var modelPart = parts.FirstOrDefault(p => p.StartsWith("model:"))?.Split(':')[1] ?? "Android Device";
            result.Add(new AdbDeviceInfo(parts[0], parts[1], modelPart));
        }
        return result;
    }

    public async Task<bool> EstablishPortForwardAsync(string serial, CancellationToken ct)
    {
        var output = await RunAdbCommandAsync($"-s {serial} forward tcp:{_localPort} tcp:{_remotePort}", ct)
            .ConfigureAwait(false);
        return !output.Contains("error", StringComparison.OrdinalIgnoreCase);
    }

    public async Task StartAsync(CancellationToken ct)
    {
        _cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        _clientSocket = new ClientWebSocket();
        await _clientSocket.ConnectAsync(new Uri($"ws://127.0.0.1:{_localPort}/"), _cts.Token).ConfigureAwait(false);
        _ = Task.Run(() => ReceiveLoopAsync(_cts.Token), _cts.Token);
    }

    private async Task ReceiveLoopAsync(CancellationToken ct)
    {
        var buffer = new byte[64 * 1024];
        try
        {
            while (_clientSocket is { State: WebSocketState.Open } && !ct.IsCancellationRequested)
            {
                var res = await _clientSocket.ReceiveAsync(buffer, ct).ConfigureAwait(false);
                if (res.MessageType == WebSocketMessageType.Close) break;
                var json = Encoding.UTF8.GetString(buffer, 0, res.Count);
                if (SignalingEnvelope.Decode(json) is { } env)
                {
                    EnvelopeReceived?.Invoke(env);
                }
            }
        }
        catch (Exception ex)
        {
            Disconnected?.Invoke(ex.Message);
        }
    }

    public Task SendAsync(SignalingEnvelope envelope, CancellationToken ct)
    {
        if (_clientSocket is not { State: WebSocketState.Open }) return Task.CompletedTask;
        var bytes = Encoding.UTF8.GetBytes(envelope.Encode());
        return _clientSocket.SendAsync(bytes, WebSocketMessageType.Text, true, ct);
    }

    private async Task<string> RunAdbCommandAsync(string args, CancellationToken ct)
    {
        var psi = new ProcessStartInfo(_adbExecutablePath, args)
        {
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true
        };
        using var proc = Process.Start(psi) ?? throw new InvalidOperationException("ADB executable not found.");
        var stdout = await proc.StandardOutput.ReadToEndAsync(ct).ConfigureAwait(false);
        var stderr = await proc.StandardError.ReadToEndAsync(ct).ConfigureAwait(false);
        await proc.WaitForExitAsync(ct).ConfigureAwait(false);
        return string.IsNullOrWhiteSpace(stdout) ? stderr : stdout;
    }

    public ValueTask DisposeAsync()
    {
        _cts?.Cancel();
        _clientSocket?.Dispose();
        return ValueTask.CompletedTask;
    }
}
