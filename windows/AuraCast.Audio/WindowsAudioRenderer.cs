using AuraCast.Models;
using Concentus.Structs;
using NAudio.CoreAudioApi;
using NAudio.Wave;

namespace AuraCast.Audio;

public sealed record AudioDeviceOption(string Id, string FriendlyName);

public sealed class WindowsAudioRenderer : IDisposable
{
    private readonly BufferedWaveProvider _waveBuffer;
    private readonly OpusDecoder _opusDecoder;
    private WasapiOut? _wasapiOut;
    private float _volume = 1.0f;
    private bool _muted;

    public int AvSyncDriftMs { get; private set; }

    public WindowsAudioRenderer()
    {
        var format = new WaveFormat(48000, 16, 2);
        _waveBuffer = new BufferedWaveProvider(format)
        {
            DiscardOnBufferOverflow = true,
            BufferDuration = TimeSpan.FromMilliseconds(250)
        };
        _opusDecoder = new OpusDecoder(48000, 2);
    }

    public IReadOnlyList<AudioDeviceOption> EnumerateOutputDevices()
    {
        using var enumerator = new MMDeviceEnumerator();
        return enumerator.EnumerateAudioEndPoints(DataFlow.Render, DeviceState.Active)
            .Select(d => new AudioDeviceOption(d.ID, d.FriendlyName))
            .ToList();
    }

    public void Start(string? deviceId = null)
    {
        Stop();
        using var enumerator = new MMDeviceEnumerator();
        var device = string.IsNullOrWhiteSpace(deviceId)
            ? enumerator.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia)
            : enumerator.GetDevice(deviceId);

        _wasapiOut = new WasapiOut(device, AudioClientShareMode.Shared, true, 20);
        _wasapiOut.Init(_waveBuffer);
        _wasapiOut.Volume = _muted ? 0f : _volume;
        _wasapiOut.Play();
    }

    public void SetVolume(float volume)
    {
        _volume = Math.Clamp(volume, 0f, 1f);
        if (_wasapiOut is not null && !_muted)
        {
            _wasapiOut.Volume = _volume;
        }
    }

    public void SetMuted(bool muted)
    {
        _muted = muted;
        if (_wasapiOut is not null)
        {
            _wasapiOut.Volume = muted ? 0f : _volume;
        }
    }

    public void PushAudioDataChannelFrame(ReadOnlySpan<byte> frame)
    {
        if (frame.Length <= 9) return;
        // Header: [8B timestampUs][1B isOpus][payload]
        var ptsUs = BitConverter.ToInt64(frame[..8]);
        var isOpus = frame[8] == 1;
        var payload = frame[9..];

        AvSyncDriftMs = (int)_waveBuffer.BufferedDuration.TotalMilliseconds;

        if (!isOpus)
        {
            _waveBuffer.AddSamples(payload.ToArray(), 0, payload.Length);
            return;
        }

        var pcmShorts = new short[960 * 2];
        var decodedSamples = _opusDecoder.Decode(payload.ToArray(), 0, payload.Length, pcmShorts, 0, 960, false);
        var pcmBytes = new byte[decodedSamples * 2 * 2];
        Buffer.BlockCopy(pcmShorts, 0, pcmBytes, 0, pcmBytes.Length);
        _waveBuffer.AddSamples(pcmBytes, 0, pcmBytes.Length);
        _ = ptsUs;
    }

    public void Stop()
    {
        _wasapiOut?.Stop();
        _wasapiOut?.Dispose();
        _wasapiOut = null;
        _waveBuffer.ClearBuffer();
    }

    public void Dispose() => Stop();
}
