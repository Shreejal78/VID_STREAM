using AuraCast.Core;
using AuraCast.Models;
using Xunit;

namespace AuraCast.Tests;

public class ProtocolAndSecurityTests
{
    [Fact]
    public void HmacPairingProof_ValidatesMatchingSecretAndRejectsTamperedNonce()
    {
        var secret = PairingCrypto.GenerateSecretBase64();
        var serverNonce = PairingCrypto.GenerateNonceBase64();
        var clientNonce = PairingCrypto.GenerateNonceBase64();
        const string deviceId = "android-test-01";

        var proof = PairingCrypto.ComputeHmacSha256(secret, serverNonce, clientNonce, deviceId);
        Assert.True(PairingCrypto.VerifyHmacProof(secret, serverNonce, clientNonce, deviceId, proof));
        Assert.False(PairingCrypto.VerifyHmacProof(secret, serverNonce + "x", clientNonce, deviceId, proof));
    }

    [Fact]
    public void SignalingEnvelope_RoundTripSerialization_PreservesFields()
    {
        var env = new SignalingEnvelope(
            Type: SignalingType.STREAM_CONFIG,
            StreamConfig: new StreamConfig(QualityPreset.SMOOTH, 1920, 1080, 60, 9000)
        );
        var json = env.Encode();
        var decoded = SignalingEnvelope.Decode(json);
        Assert.NotNull(decoded);
        Assert.Equal(SignalingType.STREAM_CONFIG, decoded!.Type);
        Assert.Equal(60, decoded.StreamConfig!.Fps);
    }

    [Fact]
    public void InputCoordinateMapper_ClampsOutOfBoundsCoordinates()
    {
        var (nx, ny) = InputCoordinateMapper.NormalizeViewerPoint(1200, -15, 1000, 2000);
        Assert.Equal(1.0f, nx);
        Assert.Equal(0.0f, ny);
    }

    [Fact]
    public void SettingsStore_PersistsPairedPhonesAndPreferences()
    {
        var tempDb = Path.Combine(Path.GetTempPath(), $"auracast_test_{Guid.NewGuid():N}.db");
        try
        {
            using var store = new SettingsStore(tempDb);
            store.UpsertPairedPhone(new PairedPhoneRecord(
                "phone-1", "Pixel 9", "192.168.1.25", TransportMode.WIFI, "enc_secret",
                DateTimeOffset.UtcNow, DateTimeOffset.UtcNow));
            store.SetPreference("clipboard_consent", "True");

            var phones = store.GetPairedPhones();
            Assert.Single(phones);
            Assert.Equal("Pixel 9", phones[0].DeviceName);
            Assert.Equal("True", store.GetPreference("clipboard_consent"));
        }
        finally
        {
            if (File.Exists(tempDb)) File.Delete(tempDb);
        }
    }
}
