using System;
using System.Linq;
using System.Text.Json.Nodes;
using System.Threading.Tasks;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.Graphics;

namespace LiveWatcher;

public sealed partial class MainWindow
{
    private async Task ShiftWeek(int delta)
    {
        if (detailUid.HasValue) detailWeek = delta == 0 ? 0 : Math.Clamp(detailWeek + delta, -520, 520);
        else weekOffset = delta == 0 ? 0 : Math.Clamp(weekOffset + delta, -520, 520);
        await Render();
    }

    private void Timeline(JsonNode data)
    {
        Body.Children.Clear();
        if (detailUid.HasValue) Body.Children.Add(Text(SelectedChannel!["room"]!.Name(), 5));
        Body.Children.Add(Pair(Text($"{data.N("year")} 年  {data.S("label")}", 3),
            Row(Btn("上周", () => ShiftWeek(-1)), Btn("本周", () => ShiftWeek(0)), Btn("下周", () => ShiftWeek(1)))));
        var feeds = data["feeds"]!.AsArray();
        if (feeds.Count == 0)
        {
            Empty("\uE787", "还没有周表", "订阅 HTTPS 或 webcal 日历，在这里查看本周安排。", Btn("添加订阅", () => EditFeed(null, detailUid), true));
            return;
        }
        var feedList = Stack();
        foreach (var feed in feeds.OfType<JsonNode>())
        {
            var label = new CheckBox { Content = feed.S("name"), IsChecked = feed.B("visible") };
            if (detailUid.HasValue) ToolTipService.SetToolTip(label, "在总时间线显示");
            label.Click += (_, _) => Safe(async () =>
            {
                await Request(new { action = "showFeed", id = feed!.S("id"), visible = label.IsChecked == true });
                await Render();
            });
            feedList.Children.Add(Pair(label, Btn("管理", () => EditFeed(feed))));
        }
        Body.Children.Add(new Expander { Header = $"显示与管理订阅  ·  {feeds.Count}", Content = feedList,
            HorizontalAlignment = HorizontalAlignment.Stretch, HorizontalContentAlignment = HorizontalAlignment.Stretch });
        var entries = data["entries"]!.AsArray().OfType<JsonNode>().Where(e =>
            detailUid.HasValue || (e.S("source") + e.S("title")).Contains(Search.Text.Trim(), StringComparison.OrdinalIgnoreCase));
        if (!entries.Any()) Body.Children.Add(Text("本周没有符合条件的日程", 0, true));
        foreach (var group in entries.GroupBy(item => item.S("date")))
        {
            Body.Children.Add(Text(group.Key, 2));
            var rows = Stack();
            foreach (var item in group)
            {
                var time = Text(item.S("timeRange"), -1);
                if (item.B("ongoing")) time.Foreground = accent;
                var row = Pair(Stack(Text(item.S("title"), 1), Text(item.S("source"), -2, true)), time);
                if (item.B("ended")) row.Opacity = .55;
                rows.Children.Add(row);
            }
            Body.Children.Add(Card(rows));
        }
    }

    private async Task EditFeed(JsonNode? feed, long? linked = null)
    {
        var url = new TextBox { Header = "周表订阅地址", Text = feed?.S("url") ?? "", PlaceholderText = "https://… 或 webcal://…" };
        var list = Channels.Select(c => c["room"]!).ToList();
        var names = new ComboBox { Header = "关联 UP 主", HorizontalAlignment = HorizontalAlignment.Stretch };
        names.Items.Add("独立订阅");
        foreach (var room in list) names.Items.Add($"{room.Name()} · {room.N("uid")}");
        names.SelectedIndex = list.FindIndex(r => r.N("uid") == (linked ?? feed?.N("uid"))) + 1;
        var result = await Dialog(feed == null ? "添加周表" : "管理周表", Stack(url, names), "保存", feed == null ? "" : "移除");
        if (result == ContentDialogResult.Primary)
        {
            long? uid = names.SelectedIndex > 0 ? list[names.SelectedIndex - 1].N("uid") : null;
            await Request(new { action = "saveFeed", id = feed?.S("id"), url = url.Text.Trim(), uid });
        }
        else if (result == ContentDialogResult.Secondary && await Confirm("移除周表", $"确认移除 {feed!.S("name")}？"))
            await Request(new { action = "removeFeed", id = feed!.S("id") });
        else return;
        if (page is "week" or "detail" or "schedule") await Render();
        else Nav.SelectedItem = Week;
    }

    private void ToggleWidget()
    {
        if (widget != null) { widget.Close(); return; }
        widgetList = Stack();
        var size = new ComboBox { ItemsSource = new[] { "小", "中", "大" }, SelectedIndex = 1 };
        var scroll = new ScrollViewer { Content = widgetList };
        TransientScrollbars.Attach(scroll);
        var root = Stack(Pair(Text("正在直播", 2), Row(size, Btn("主窗口", () => { ShowMain(); return Task.CompletedTask; }))), scroll);
        root.SizeChanged += (_, e) => scroll.MaxHeight = Math.Max(40, e.NewSize.Height - 72);
        root.VerticalAlignment = VerticalAlignment.Stretch;
        root.Padding = new Thickness(14);
        root.RequestedTheme = Root.RequestedTheme;
        var view = new Window { Title = "Live Watcher · 直播", Content = root, SystemBackdrop = new MicaBackdrop() };
        widget = view;
        view.AppWindow.SetIcon(IconPath);
        void Resize()
        {
            var (width, height) = size.SelectedIndex switch { 0 => (300, 220), 2 => (430, 590), _ => (355, 410) };
            view.AppWindow.Resize(new SizeInt32(width, height));
        }
        size.SelectionChanged += (_, _) => Resize();
        Resize();
        if (view.AppWindow.Presenter is OverlappedPresenter p) p.IsAlwaysOnTop = true;
        view.Closed += (_, _) => { widget = null; widgetList = null; };
        view.Activate();
        UpdateWidget();
    }

    private void UpdateWidget()
    {
        if (widgetList == null) return;
        widgetList.Children.Clear();
        foreach (var room in Channels.Select(c => c["room"]!).Where(r => r.N("live_status") == 1))
        {
            var button = Btn(room.Name(), () => OpenRoom(room.N("room_id")));
            button.HorizontalAlignment = HorizontalAlignment.Stretch;
            button.Content = Stack(Text(room.Name(), 1), Text(room.S("title"), -2, true));
            widgetList.Children.Add(button);
        }
        if (widgetList.Children.Count == 0) widgetList.Children.Add(Text("暂时没有人开播", 0, true));
    }
}
