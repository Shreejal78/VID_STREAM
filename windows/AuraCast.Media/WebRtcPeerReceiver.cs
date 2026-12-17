using System.Text;
using AuraCast.Models;
using SIPSorcery.Net;
using SIPSorceryMedia.Abstractions;

namespace AuraCast.Media;

public sealed class WebRtcPeerReceiver : IDisposable
{
    private RTCPeerConnection? _pc;
    private RTCDataChannel? _controlChannel;

    public event Action<IceCandidatePayload>? LocalIceCandidateGenerated;
    public event Action<byte[]>? AudioPacketReceived;
    public event Action<int, int, byte[]>? RawVideoFrameReceived;
    public event Action<string>? IceStateChanged;

    public async Task<SdpPayload> HandleOfferAndCreateAnswerAsync(SdpPayload offer, bool localNetworkOnly)
    {
        Dispose();

        var config = new RTCConfiguration
        {
            iceServers = localNetworkOnly
                ? new List<RTCIceServer>()
                : new List<RTCIceServer> { new() { urls = "stun:stun.l.google.com:19302" } }
        };

        _pc = new RTCPeerConnection(config);
        _pc.onicecandidate += c =>
        {
            if (c is null) return;
            LocalIceCandidateGenerated?.Invoke(new IceCandidatePayload(c.sdpMid ?? "0", c.sdpMLineIndex, c.candidate));
        };
        _pc.oniceconnectionstatechange += state => IceStateChanged?.Invoke(state.ToString());
        _pc.ondatachannel += dc =>
        {
            if (dc.label == "auracast-control")
            {
                _controlChannel = dc;
            }
            else if (dc.label == "auracast-audio")
            {
                dc.onmessage += (_, _, data) => AudioPacketReceived?.Invoke(data);
            }
        };

        _pc.OnVideoFrameReceived += (_, width, height, sample, _) =>
        {
            RawVideoFrameReceived?.Invoke((int)width, (int)height, sample);
        };

        var remoteDesc = new RTCSessionDescriptionInit
        {
            type = RTCSdpType.offer,
            sdp = offer.Sdp
        };
        _pc.setRemoteDescription(remoteDesc);

        var answer = _pc.createAnswer();
        await _pc.setLocalDescription(answer).ConfigureAwait(false);
        return new SdpPayload("answer", answer.sdp);
    }

    public void AddRemoteIceCandidate(IceCandidatePayload candidate)
    {
        _pc?.addIceCandidate(new RTCIceCandidateInit
        {
            sdpMid = candidate.SdpMid,
            sdpMLineIndex = (ushort)candidate.SdpMLineIndex,
            candidate = candidate.Candidate
        });
    }

    public void SendControlCommand(ControlCommand command)
    {
        if (_controlChannel?.readyState == RTCDataChannelState.open)
        {
            _controlChannel.send(command.Encode());
        }
    }

    public void Dispose()
    {
        _controlChannel = null;
        _pc?.Close("session ended");
        _pc?.Dispose();
        _pc = null;
    }
}
