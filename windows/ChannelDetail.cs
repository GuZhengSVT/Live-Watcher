using System;
using System.Linq;
using System.Text.Json.Nodes;
using System.Threading.Tasks;
using Microsoft.UI;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.System;

namespace LiveWatcher;

public sealed partial class MainWindow
{
    private long? detailUid;
    private string previousPage = "all";
    private double previousOffset, detailOffset;
    private int detailWeek;
    private bool returning;
    private JsonNode? SelectedChannel => Channels.FirstOrDefault(c => c["room"]!.N("uid") == detailUid);

    private Task Details(JsonNode channel)
    {
        var uid = channel["room"]!.N("uid");
        var item = Nav.MenuItems.OfType<NavigationViewItem>().FirstOrDefault(i => i.Tag is long id && id == uid);
        if (item != null) Nav.SelectedItem = item;
        return Task.CompletedTask;
    }

    private void ReturnToList()
    {
        returning = true;
        Nav.SelectedItem = previousPage switch { "week" => Week, "settings" => Settings, "live" => Live, _ => All };
    }

    private void RestoreOffset(double offset)
    {
        Scroll.UpdateLayout();
        Scroll.ChangeView(null, Math.Min(offset, Scroll.ScrollableHeight), null, true);
    }

    private void OnDetailBack(object sender, RoutedEventArgs args) => Safe(async () =>
    {
        if (page == "schedule")
        {
            page = "detail";
            var uid = detailUid;
            await Render();
            if (page == "detail" && uid == detailUid) RestoreOffset(detailOffset);
        }
        else if (page == "detail") ReturnToList();
    });

    private async Task OpenSchedule()
    {
        detailOffset = Scroll.VerticalOffset;
        detailWeek = 0;
        page = "schedule";
        Scroll.ChangeView(null, 0, null, true);
        await Render();
    }

    private async Task DetailPage(JsonNode channel, int token)
    {
        var room = channel["room"]!;
        long uid = room.N("uid");
        var next = await Request(new { action = "channelUpcoming", uid, zone = Core.Zone });
        if (token != revision) return;

        var content = Stack(ProfileHeader(channel));
        content.Spacing = 23;
        if (IsLive(channel))
        {
            var preview = LivePreview(channel);
            var button = TileButton(channel, preview, true);
            var title = Text(string.IsNullOrWhiteSpace(room.S("title")) ? $"{room.Name()}的直播间" : room.S("title"), 4);
            title.TextWrapping = TextWrapping.Wrap;
            title.IsTextSelectionEnabled = true;
            content.Children.Add(LimitWidth(Stack(Text("正在直播", 3), button, title), 640));
        }
        content.Children.Add(Reminders(channel));
        content.Children.Add(Upcoming(next!, uid));
        var info = $"UID {uid}   ·   直播间 {room.N("room_id")}";
        // Station timestamps use the Apple reference date (2001-01-01 UTC).
        if (channel["checked"]?.GetValue<double>() is double seconds && seconds > 0 && seconds < 2.5e11)
        {
            var last = DateTimeOffset.FromUnixTimeSeconds(978307200 + (long)seconds).ToLocalTime();
            info += $"   ·   {(channel.B("unavailable") ? "最近成功检测" : "最近检测")} {last:MM/dd HH:mm}";
        }
        var footer = Text(info, -2, true);
        footer.IsTextSelectionEnabled = true;
        footer.TextWrapping = TextWrapping.Wrap;
        content.Children.Add(footer);
        Body.Children.Clear();
        Body.Children.Add(LimitWidth(content, 820));
    }

    private static Grid LimitWidth(UIElement child, int width)
    {
        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { MaxWidth = width });
        grid.Children.Add(child);
        return grid;
    }

    private Grid ProfileHeader(JsonNode channel)
    {
        var room = channel["room"]!;
        long uid = room.N("uid");
        bool live = IsLive(channel);
        var picture = new Border
        {
            Child = Avatar(room, 110), CornerRadius = new CornerRadius(64),
            Padding = new Thickness(3), BorderThickness = new Thickness(live ? 3 : 0),
            BorderBrush = new SolidColorBrush(LiveColor), VerticalAlignment = VerticalAlignment.Center
        };
        var state = Text(channel.B("unavailable") ? "状态未知" : live ? "直播中" :
            room.N("live_status") == 2 ? "轮播中" : "未开播", -2);
        if (live) state.Foreground = new SolidColorBrush(Colors.White);
        var badge = new Border
        {
            Child = state, Background = new SolidColorBrush(live ? LiveColor : ColorHelper.FromArgb(42, 128, 128, 128)),
            Padding = new Thickness(8, 2, 8, 2), CornerRadius = new CornerRadius(live ? 5 : 12),
            HorizontalAlignment = HorizontalAlignment.Left
        };
        var name = Text(room.Name(), 14);
        name.TextWrapping = TextWrapping.Wrap;
        name.MaxLines = 2;
        name.IsTextSelectionEnabled = true;
        var bio = Stack(badge, name);
        bio.Spacing = 6;
        if (!string.IsNullOrWhiteSpace(room.S("signature")))
        {
            var signature = Text(room.S("signature").Trim(), 0, true);
            signature.TextWrapping = TextWrapping.Wrap;
            signature.MaxLines = 4;
            signature.IsTextSelectionEnabled = true;
            bio.Children.Add(signature);
        }
        var more = More(channel);
        var actions = Row(Btn(live ? "观看直播" : "打开直播间", () => OpenRoom(room.N("room_id")), true),
            Btn("动态", async () => await Launcher.LaunchUriAsync(new Uri($"https://space.bilibili.com/{uid}/dynamic"))),
            Btn("周表", OpenSchedule), more);
        actions.Margin = new Thickness(0, 6, 0, 0);
        bio.Children.Add(actions);
        var header = new Grid { ColumnSpacing = 22 };
        header.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        header.ColumnDefinitions.Add(new ColumnDefinition());
        header.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        header.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        Grid.SetColumn(bio, 1);
        header.Children.Add(picture);
        header.Children.Add(bio);
        header.SizeChanged += (_, e) =>
        {
            bool narrow = e.NewSize.Width < 455;
            header.RowSpacing = narrow ? 12 : 0;
            Grid.SetColumn(bio, narrow ? 0 : 1);
            Grid.SetColumnSpan(bio, narrow ? 2 : 1);
            Grid.SetRow(bio, narrow ? 1 : 0);
        };
        return header;
    }

    private async Task Unfollow(JsonNode room)
    {
        if (!await Confirm("取消关注", $"确认取消关注 {room.Name()}？")) return;
        await Request(new { action = "remove", uid = room.N("uid") });
        await Render();
        await Check();
    }

    private StackPanel Reminders(JsonNode channel)
    {
        long uid = channel["room"]!.N("uid");
        bool saved = channel.B("alerts");
        var toggle = new ToggleSwitch { IsOn = saved, OnContent = "", OffContent = "", MinWidth = 0 };
        Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(toggle, "此 UP 主的开播提醒");
        toggle.Toggled += (_, _) => Safe(async () =>
        {
            if (!toggle.IsEnabled) return;
            toggle.IsEnabled = false;
            try
            {
                await Request(new { action = "channelAlerts", uid, enabled = toggle.IsOn });
                saved = toggle.IsOn;
                UpdateSidebar();
            }
            catch { toggle.IsOn = saved; throw; }
            finally { toggle.IsEnabled = true; }
        });
        var note = Text(Prefs.B("alerts") ? "开播时发送 Windows 通知。" : "全局开播通知已关闭，此处设置会保留。", -1, true);
        note.TextWrapping = TextWrapping.Wrap;
        var rule = Text(channel["categoryRules"] == null ? "跟随全局设置" : "使用自定义分区", -1, true);
        var edit = Btn("提醒设置", async () =>
        {
            await Rules(uid);
            if (detailUid == uid && page == "detail") await Render();
        });
        var divider = new Border { Height = 1, Background = new SolidColorBrush(ColorHelper.FromArgb(54,128,128,128)) };
        return Stack(Text("开播提醒", 3), Card(Stack(Pair(Stack(Text("此 UP 主的开播提醒"), note), toggle),
            divider, Pair(Stack(Text("分区规则"), rule), edit))));
    }

    private StackPanel Upcoming(JsonNode next, long uid)
    {
        var rows = Stack();
        var panel = Stack(Text("近期日程", 3));
        if (!next.B("hasFeeds"))
        {
            var hint = Text("导入 ICS 订阅后，近期日程会显示在这里。", -1, true);
            hint.TextWrapping = TextWrapping.Wrap;
            rows.Children.Add(Pair(Stack(Text("尚未关联周表"), hint), Btn("导入订阅", () => EditFeed(null, uid))));
        }
        else
        {
            panel.Children.Clear();
            panel.Children.Add(Pair(Text("近期日程", 3), Btn("查看周表", OpenSchedule)));
            foreach (var item in next["entries"]!.AsArray().OfType<JsonNode>())
            {
                var date = Text($"{item.S("date")}   {item.S("timeRange")}", -1, true);
                if (item.B("ongoing")) date.Foreground = accent;
                rows.Children.Add(Stack(Text(item.S("title"), 1), date));
            }
            if (rows.Children.Count == 0) rows.Children.Add(Text("未来两周暂无日程", 0, true));
        }
        panel.Children.Add(Card(rows));
        return panel;
    }
}
