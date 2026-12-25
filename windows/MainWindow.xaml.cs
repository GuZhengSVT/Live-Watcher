using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text.Json.Nodes;
using System.Threading.Tasks;
using Microsoft.UI;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.Graphics;
using Windows.System;

namespace LiveWatcher;

public sealed partial class MainWindow : Window
{
    private static readonly string IconPath = Path.Combine(AppContext.BaseDirectory, "LiveWatcher.ico");
    private readonly DispatcherTimer timer = new() { Interval = TimeSpan.FromSeconds(5) };
    private readonly Tray tray;
    private readonly nint hwnd;
    private JsonNode station = null!;
    private JsonNode Prefs => station["preferences"]!;
    private IEnumerable<JsonNode> Channels => station["channels"]!.AsArray().OfType<JsonNode>();
    private string page = "all";
    private bool loaded, quitting, polling, dialogOpen;
    private int pending, revision, weekOffset;
    private DateTime nextCheck, nextFeeds, nextDav;
    private long lastRoom;
    private double font = 14;
    private SolidColorBrush accent = new(Colors.Teal);
    private Window? widget;
    private StackPanel? widgetList;

    public MainWindow()
    {
        InitializeComponent();
        TransientScrollbars.Attach(Nav);
        Nav.DisplayModeChanged += (_, _) => UpdateHeader();
        Title = "Live Watcher";
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(TitleBar);
        SystemBackdrop = new MicaBackdrop();
        AppWindow.SetIcon(IconPath);
        Brand.Source = new BitmapImage(new Uri(Path.Combine(AppContext.BaseDirectory, "brand.png")));
        hwnd = WinRT.Interop.WindowNative.GetWindowHandle(this);
        tray = new Tray(hwnd, IconPath, action => DispatcherQueue.TryEnqueue(() => Safe(() => TrayAction(action))));
        AppWindow.Closing += (_, e) =>
        {
            if (!quitting && tray.Available) { e.Cancel = true; AppWindow.Hide(); }
        };
        Closed += (_, _) => { timer.Stop(); widget?.Close(); tray.Dispose(); };
        timer.Tick += (_, _) => Safe(Tick);
        Root.SizeChanged += (_, e) =>
        {
            Search.Width = Math.Clamp(e.NewSize.Width - 540, 115, 245);
            UpdateHeader();
        };
        Body.SizeChanged += (_, e) =>
        {
            if (loaded && page is "all" or "live" &&
                (Columns(e.NewSize.Width, true) != Columns(e.PreviousSize.Width, true) ||
                 Columns(e.NewSize.Width, false) != Columns(e.PreviousSize.Width, false)))
                Dashboard();
        };
        if (AppWindow.Presenter is OverlappedPresenter presenter)
        {
            presenter.PreferredMinimumWidth = 680;
            presenter.PreferredMinimumHeight = 500;
        }
        var work = DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Primary).WorkArea;
        AppWindow.Resize(new SizeInt32(Math.Min(1240, work.Width), Math.Min(820, work.Height)));
    }

    internal void ShowMain()
    {
        AppWindow.Show();
        if (AppWindow.Presenter is OverlappedPresenter p && p.State == OverlappedPresenterState.Minimized) p.Restore();
        Activate();
        Tray.SetForegroundWindow(hwnd);
    }

    private async Task TrayAction(int choice)
    {
        switch (choice)
        {
            case 1: ShowMain(); break;
            case 2: if (loaded) await Check(); break;
            case 3: if (loaded) ToggleWidget(); break;
            case 4: ShowMain(); Nav.SelectedItem = Settings; break;
            case 5: quitting = true; Close(); break;
            case 6: if (lastRoom > 0) await OpenRoom(lastRoom); break;
        }
    }

    private async void Safe(Func<Task> task)
    {
        try { await task(); }
        catch (Exception e)
        {
            if (!quitting) Warn(e.Message);
            App.Log(e);
        }
    }

    private void Warn(string message)
    {
        Notice.Message = message;
        Notice.IsOpen = true;
    }

    private void OnLoaded(object sender, RoutedEventArgs args) => Safe(async () =>
    {
        if (loaded) return;
        Nav.SelectedItem = All;
        await Request(new { action = "load" });
        loaded = true;
        ApplyAppearance();
        await Render();
        timer.Start();
        if (Environment.GetCommandLineArgs().Contains("--tray") && tray.Available) AppWindow.Hide();
        await Tick();
    });

    private async Task<JsonNode?> Request(object command)
    {
        pending++;
        Busy.IsActive = true;
        try
        {
            var result = await Core.Call(command);
            if (result["station"] is JsonNode snapshot) station = snapshot;
            if (result["issue"] is JsonNode issue) Warn(issue.ToString());
            foreach (var room in result["events"]!.AsArray().OfType<JsonNode>())
            {
                lastRoom = room.N("room_id");
                tray.Notify(room.Name(), room.S("title"), Prefs.B("sound"));
            }
            return result["data"];
        }
        finally { Busy.IsActive = --pending != 0; }
    }

    private async Task Tick()
    {
        if (pending > 0 || polling || dialogOpen) return;
        polling = true;
        try
        {
            var now = DateTime.UtcNow;
            if (now >= nextCheck) await Check();
            if (now >= nextFeeds)
            {
                nextFeeds = now.AddMinutes(5);
                await Request(new { action = "refreshFeeds", force = false });
                if (page is "week" or "detail" or "schedule") await Render();
            }
            if (now >= nextDav)
            {
                nextDav = now.AddMinutes(5);
                var connection = ReadConnection();
                if (connection?.Automatic == true) await Sync(connection, "Sync", false);
            }
        }
        finally { polling = false; }
    }

    private async Task Check()
    {
        if (!Refresh.IsEnabled) return;
        Refresh.IsEnabled = false;
        try
        {
            await Request(new { action = "refresh" });
            UpdateSidebar();
            Status.Text = $"{Channels.Count(r => r["room"]!.N("live_status") == 1)} 人直播中   ·   关注 {Channels.Count()} 人   ·   {DateTime.Now:HH:mm:ss} 检测";
            if (page is "live" or "all") Dashboard();
            if (page == "detail") await Render();
            UpdateWidget();
        }
        finally
        {
            nextCheck = DateTime.UtcNow.AddSeconds(Math.Clamp(Prefs.N("interval"), 15, 3600));
            Refresh.IsEnabled = true;
        }
    }

    private void OnRefresh(object sender, RoutedEventArgs args) => Safe(async () =>
    {
        Notice.IsOpen = false;
        if (!loaded) { OnLoaded(sender, args); return; }
        if (page is "week" or "schedule")
        {
            await Request(new { action = "refreshFeeds", force = true });
            await Render();
        }
        else await Check();
    });

    private void OnAdd(object sender, RoutedEventArgs args) => Safe(async () =>
    {
        if (!loaded) return;
        if (page is "week" or "schedule") await EditFeed(null, detailUid);
        else await Follow();
    });

    private void OnNavigate(NavigationView sender, NavigationViewSelectionChangedEventArgs args)
    {
        if (updatingSidebar || args.SelectedItem is not NavigationViewItem item) return;
        if (item.Tag is long uid)
        {
            if (detailUid == null)
            {
                previousPage = page;
                previousOffset = Scroll.VerticalOffset;
            }
            detailUid = uid;
            page = "detail";
            Scroll.ChangeView(null, 0, null, true);
            Safe(Render);
            return;
        }
        if (item.Tag is not string target) return;
        detailUid = null;
        page = target;
        bool restore = returning;
        returning = false;
        if (!restore)
        {
            Scroll.ChangeView(null, 0, null, true);
            Search.Text = "";
        }
        if (loaded) Safe(async () =>
        {
            await Render();
            if (restore && page == target) RestoreOffset(previousOffset);
        });
    }

    private void OnSearch(object sender, TextChangedEventArgs args)
    {
        if (loaded) Safe(Render);
    }

    private void UpdateHeader()
    {
        Header.Margin = Nav.DisplayMode == NavigationViewDisplayMode.Minimal
            ? new Thickness(30, 0, 0, 0) : new Thickness(0);
        Heading.Text = page switch { "detail" => "主播详情", "schedule" => "主播周表",
            "settings" => "设置", "week" => "时间线", "live" => "正在直播", _ => "全部关注" };
        DetailBack.Visibility = detailUid.HasValue ? Visibility.Visible : Visibility.Collapsed;
        AddLabel.Text = page is "week" or "schedule" ? "添加订阅" : "添加 UP 主";
        Refresh.Visibility = page == "settings" ? Visibility.Collapsed : Visibility.Visible;
        Add.Visibility = page is "settings" or "detail" ? Visibility.Collapsed : Visibility.Visible;
        Search.Visibility = detailUid.HasValue || page == "settings" || Root.ActualWidth < 675 ? Visibility.Collapsed : Visibility.Visible;
        Search.PlaceholderText = page == "week" ? "搜索日程" : "搜索昵称、标题或 UID";
    }

    private async Task Render()
    {
        int token = ++revision;
        UpdateSidebar();
        if (detailUid.HasValue && SelectedChannel == null)
        {
            ReturnToList();
            return;
        }
        UpdateHeader();
        switch (page)
        {
            case "settings": SettingsPage(); break;
            case "detail":
                await DetailPage(SelectedChannel!, token);
                break;
            case "schedule":
            case "week":
                var data = await Request(new { action = "timeline", offset = detailUid.HasValue ? detailWeek : weekOffset,
                    uid = detailUid, zone = Core.Zone });
                if (token == revision) Timeline(data!);
                break;
            default: Dashboard(); break;
        }
        UpdateWidget();
    }

    private string sidebarIdentity = "";
    private bool updatingSidebar;

    private void UpdateSidebar()
    {
        var channels = Channels.ToArray();
        var identity = string.Join("|", channels.Select(c =>
        {
            var r = c["room"]!;
            return $"{r.N("uid")}/{r.Name()}/{r.N("live_status")}/{r.S("face")}/{c.B("alerts")}";
        }));
        if (identity == sidebarIdentity) return;
        sidebarIdentity = identity;
        updatingSidebar = true;
        try { RebuildSidebar(channels); }
        finally { updatingSidebar = false; }
    }

    private void RebuildSidebar(JsonNode[] channels)
    {
        while (Nav.MenuItems.Count > 3) Nav.MenuItems.RemoveAt(3);
        if (channels.Length == 0) return;
        Nav.MenuItems.Add(new NavigationViewItemHeader { Content = "关注的 UP 主" });
        foreach (var channel in channels)
        {
            var room = channel["room"]!;
            long uid = room.N("uid");
            var entry = new NavigationViewItem
            {
                Content = SidebarLabel(channel), Tag = uid,
                HorizontalContentAlignment = HorizontalAlignment.Stretch
            };
            Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(entry, room.Name());
            ToolTipService.SetToolTip(entry, room.Name());
            Nav.MenuItems.Add(entry);
            if (uid == detailUid) Nav.SelectedItem = entry;
        }
    }

    private void ApplyAppearance()
    {
        var value = Prefs["appearance"]!;
        font = Math.Clamp(value["fontSize"]!.GetValue<double>(), 12, 22);
        Root.RequestedTheme = value.S("mode") switch {
            "dark" => ElementTheme.Dark, "light" => ElementTheme.Light, _ => ElementTheme.Default };
        bool dark = Root.ActualTheme == ElementTheme.Dark;
        var rgb = value.S("palette") switch {
            "white" => (0x4A,0x6B,0x94), "black" => (0x88,0x8A,0x90),
            "claude" => (0xCC,0x72,0x50), "winter" => (0x49,0x85,0xCF), _ => (0x15,0x99,0x77) };
        var (r,g,b) = rgb;
        accent = new SolidColorBrush(ColorHelper.FromArgb(255, (byte)r, (byte)g, (byte)b));
        Root.Background = new SolidColorBrush(ColorHelper.FromArgb((byte)(dark ? 24 : 18), (byte)r,(byte)g,(byte)b));
        Add.Background = accent;
        Add.Foreground = new SolidColorBrush(Colors.White);
    }

    private static async Task OpenRoom(long id) =>
        await Launcher.LaunchUriAsync(new Uri($"https://live.bilibili.com/{id}"));
}
