using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using AuraCast.Desktop.ViewModels;
using AuraCast.Models;

namespace AuraCast.Desktop;

public partial class MainWindow : Window
{
    private readonly MainViewModel _vm = new();
    private Point? _dragStart;

    public MainWindow()
    {
        InitializeComponent();
        DataContext = _vm;
        Closed += (_, _) => _vm.Dispose();
    }

    private void ShowPage(UIElement target, DesktopPage page)
    {
        PageHome.Visibility = Visibility.Collapsed;
        PageConnect.Visibility = Visibility.Collapsed;
        PageLive.Visibility = Visibility.Collapsed;
        PageDevices.Visibility = Visibility.Collapsed;
        PageRecordings.Visibility = Visibility.Collapsed;
        PageSettings.Visibility = Visibility.Collapsed;
        PageDiagnostics.Visibility = Visibility.Collapsed;
        PageAbout.Visibility = Visibility.Collapsed;
        target.Visibility = Visibility.Visible;
        _vm.CurrentPage = page;
    }

    private void NavHome_Click(object sender, RoutedEventArgs e) => ShowPage(PageHome, DesktopPage.Home);
    private void NavConnect_Click(object sender, RoutedEventArgs e) => ShowPage(PageConnect, DesktopPage.ConnectDevice);
    private void NavLive_Click(object sender, RoutedEventArgs e) => ShowPage(PageLive, DesktopPage.LiveMirroring);
    private void NavDevices_Click(object sender, RoutedEventArgs e) => ShowPage(PageDevices, DesktopPage.DeviceManager);
    private void NavRecordings_Click(object sender, RoutedEventArgs e) => ShowPage(PageRecordings, DesktopPage.RecordingLibrary);
    private void NavSettings_Click(object sender, RoutedEventArgs e) => ShowPage(PageSettings, DesktopPage.Settings);
    private void NavDiagnostics_Click(object sender, RoutedEventArgs e) => ShowPage(PageDiagnostics, DesktopPage.Diagnostics);
    private void NavAbout_Click(object sender, RoutedEventArgs e) => ShowPage(PageAbout, DesktopPage.About);

    private async void RefreshUsb_Click(object sender, RoutedEventArgs e)
    {
        await _vm.RefreshUsbDevicesAsync();
        ShowPage(PageConnect, DesktopPage.ConnectDevice);
    }

    private async void ConnectUsbItem_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: AdbDeviceInfo dev })
        {
            await _vm.ConnectUsbDeviceAsync(dev);
            ShowPage(PageLive, DesktopPage.LiveMirroring);
        }
    }

    private void Screenshot_Click(object sender, RoutedEventArgs e) => _vm.CaptureScreenshot();
    private void ToggleMute_Click(object sender, RoutedEventArgs e) => _vm.IsMuted = !_vm.IsMuted;
    private void NavPhoneBack_Click(object sender, RoutedEventArgs e) => _vm.Control.SendNav(ControlAction.NAV_BACK);
    private void NavPhoneHome_Click(object sender, RoutedEventArgs e) => _vm.Control.SendNav(ControlAction.NAV_HOME);
    private void NavPhoneRecents_Click(object sender, RoutedEventArgs e) => _vm.Control.SendNav(ControlAction.NAV_RECENTS);

    private void ForgetPhone_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: string id }) _vm.ForgetPhone(id);
    }

    private void ToggleTheme_Click(object sender, RoutedEventArgs e)
    {
        _vm.IsDarkTheme = !_vm.IsDarkTheme;
        var uri = new Uri(_vm.IsDarkTheme ? "Themes/DarkTheme.xaml" : "Themes/LightTheme.xaml", UriKind.Relative);
        Application.Current.Resources.MergedDictionaries.Clear();
        Application.Current.Resources.MergedDictionaries.Add(new ResourceDictionary { Source = uri });
    }

    private void ResetApp_Click(object sender, RoutedEventArgs e) => _vm.ResetAllSettings();

    private void Viewer_MouseDown(object sender, MouseButtonEventArgs e)
    {
        _dragStart = e.GetPosition(LiveVideoImage);
    }

    private void Viewer_MouseUp(object sender, MouseButtonEventArgs e)
    {
        if (_dragStart is not { } start) return;
        var end = e.GetPosition(LiveVideoImage);
        var w = LiveVideoImage.ActualWidth;
        var h = LiveVideoImage.ActualHeight;
        var dist = Math.hypot(end.X - start.X, end.Y - start.Y);
        if (dist < 6)
        {
            _vm.Control.SendTap(end.X, end.Y, w, h);
        }
        else
        {
            _vm.Control.SendDrag(start.X, start.Y, end.X, end.Y, w, h);
        }
        _dragStart = null;
    }

    private void Viewer_MouseWheel(object sender, MouseWheelEventArgs e)
    {
        var pos = e.GetPosition(LiveVideoImage);
        _vm.Control.SendScroll(pos.X, pos.Y, LiveVideoImage.ActualWidth, LiveVideoImage.ActualHeight, e.Delta > 0 ? 1f : -1f);
    }
}
