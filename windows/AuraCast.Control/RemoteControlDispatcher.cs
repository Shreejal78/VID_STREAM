using AuraCast.Core;
using AuraCast.Media;
using AuraCast.Models;

namespace AuraCast.Control;

public sealed class RemoteControlDispatcher
{
    private readonly WebRtcPeerReceiver _peer;
    private string? _sessionToken;

    public bool ClipboardSyncConsented { get; set; }

    public RemoteControlDispatcher(WebRtcPeerReceiver peer)
    {
        _peer = peer;
    }

    public void SetSessionToken(string? token) => _sessionToken = token;

    public void SendTap(double cursorX, double cursorY, double width, double height)
    {
        if (_sessionToken is null) return;
        var (nx, ny) = InputCoordinateMapper.NormalizeViewerPoint(cursorX, cursorY, width, height);
        _peer.SendControlCommand(new ControlCommand(ControlAction.TAP, _sessionToken, nx, ny));
    }

    public void SendLongPress(double cursorX, double cursorY, double width, double height)
    {
        if (_sessionToken is null) return;
        var (nx, ny) = InputCoordinateMapper.NormalizeViewerPoint(cursorX, cursorY, width, height);
        _peer.SendControlCommand(new ControlCommand(ControlAction.LONG_PRESS, _sessionToken, nx, ny, DurationMs: 700));
    }

    public void SendDrag(double startX, double startY, double endX, double endY, double width, double height)
    {
        if (_sessionToken is null) return;
        var (sx, sy) = InputCoordinateMapper.NormalizeViewerPoint(startX, startY, width, height);
        var (ex, ey) = InputCoordinateMapper.NormalizeViewerPoint(endX, endY, width, height);
        _peer.SendControlCommand(new ControlCommand(ControlAction.DRAG, _sessionToken, sx, sy, ex, ey, DurationMs: 240));
    }

    public void SendScroll(double cursorX, double cursorY, double width, double height, float deltaY)
    {
        if (_sessionToken is null) return;
        var (nx, ny) = InputCoordinateMapper.NormalizeViewerPoint(cursorX, cursorY, width, height);
        _peer.SendControlCommand(new ControlCommand(ControlAction.SCROLL, _sessionToken, nx, ny, DeltaY: deltaY));
    }

    public void SendNav(ControlAction navAction)
    {
        if (_sessionToken is null) return;
        _peer.SendControlCommand(new ControlCommand(navAction, _sessionToken));
    }

    public void SendTextInput(string text)
    {
        if (_sessionToken is null || string.IsNullOrEmpty(text)) return;
        _peer.SendControlCommand(new ControlCommand(ControlAction.TEXT_INPUT, _sessionToken, Text: text));
    }

    public void SendClipboardText(string text)
    {
        if (_sessionToken is null || !ClipboardSyncConsented || string.IsNullOrEmpty(text)) return;
        _peer.SendControlCommand(new ControlCommand(ControlAction.CLIPBOARD_SYNC, _sessionToken, Text: text));
    }
}
