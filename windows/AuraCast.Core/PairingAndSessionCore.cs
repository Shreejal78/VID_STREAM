using System.Security.Cryptography;
using System.Text;
using AuraCast.Models;

namespace AuraCast.Core;

public static class PairingCrypto
{
    public static string GenerateSecretBase64(int bytes = 32)
    {
        var buffer = RandomNumberGenerator.GetBytes(bytes);
        return Convert.ToBase64String(buffer);
    }

    public static string GenerateNonceBase64(int bytes = 24) => GenerateSecretBase64(bytes);

    public static string GenerateSixDigitPin() =>
        RandomNumberGenerator.GetInt32(100_000, 1_000_000).ToString();

    public static string ComputeHmacSha256(
        string secretBase64,
        string serverNonce,
        string clientNonce,
        string deviceId)
    {
        var secret = Convert.FromBase64String(secretBase64);
        var payload = Encoding.UTF8.GetBytes($"{serverNonce}|{clientNonce}|{deviceId}");
        using var hmac = new HMACSHA256(secret);
        return Convert.ToBase64String(hmac.ComputeHash(payload));
    }

    public static bool VerifyHmacProof(
        string secretBase64,
        string serverNonce,
        string clientNonce,
        string deviceId,
        string providedProofBase64)
    {
        try
        {
            var expected = Convert.FromBase64String(
                ComputeHmacSha256(secretBase64, serverNonce, clientNonce, deviceId));
            var actual = Convert.FromBase64String(providedProofBase64);
            return CryptographicOperations.FixedTimeEquals(expected, actual);
        }
        catch
        {
            return false;
        }
    }

    public static string BuildPairingUri(string serverId, string serverName, string host, int port, string secretBase64, string pin)
    {
        return $"auracast://pair?id={Uri.EscapeDataString(serverId)}" +
               $"&name={Uri.EscapeDataString(serverName)}" +
               $"&host={Uri.EscapeDataString(host)}" +
               $"&port={port}" +
               $"&secret={Uri.EscapeDataString(secretBase64)}" +
               $"&pin={Uri.EscapeDataString(pin)}&v=1";
    }
}

public interface ISecretProtector
{
    string Protect(string plaintext);
    string Unprotect(string protectedBase64);
}

public sealed class WindowsDpapiProtector : ISecretProtector
{
    private static readonly byte[] Entropy = Encoding.UTF8.GetBytes("AuraCast.Pairing.v1");

    public string Protect(string plaintext)
    {
        var data = Encoding.UTF8.GetBytes(plaintext);
        if (OperatingSystem.IsWindows())
        {
            var cipher = ProtectedData.Protect(data, Entropy, DataProtectionScope.CurrentUser);
            return Convert.ToBase64String(cipher);
        }
        throw new PlatformNotSupportedException("Windows DPAPI is only available on Windows.");
    }

    public string Unprotect(string protectedBase64)
    {
        var cipher = Convert.FromBase64String(protectedBase64);
        if (OperatingSystem.IsWindows())
        {
            var plain = ProtectedData.Unprotect(cipher, Entropy, DataProtectionScope.CurrentUser);
            return Encoding.UTF8.GetString(plain);
        }
        throw new PlatformNotSupportedException("Windows DPAPI is only available on Windows.");
    }
}

public static class InputCoordinateMapper
{
    public static (float normX, float normY) NormalizeViewerPoint(
        double cursorX,
        double cursorY,
        double viewerWidth,
        double viewerHeight)
    {
        if (viewerWidth <= 1 || viewerHeight <= 1) return (0f, 0f);
        var nx = Math.Clamp((float)(cursorX / viewerWidth), 0f, 1f);
        var ny = Math.Clamp((float)(cursorY / viewerHeight), 0f, 1f);
        return (nx, ny);
    }
}

public enum ConnectionLifecycleState
{
    Disconnected,
    Listening,
    Authenticating,
    Negotiating,
    Streaming,
    Reconnecting,
    Error
}

public sealed class SessionStateMachine
{
    public ConnectionLifecycleState State { get; private set; } = ConnectionLifecycleState.Disconnected;
    public TransportMode ActiveTransport { get; private set; } = TransportMode.WIFI;
    public string? LastError { get; private set; }

    public void SwitchTransport(TransportMode mode)
    {
        ActiveTransport = mode;
    }

    public void TransitionTo(ConnectionLifecycleState next, string? error = null)
    {
        State = next;
        LastError = error;
    }
}
