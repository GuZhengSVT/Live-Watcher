using System;
using System.Linq;
using System.Text.Json.Nodes;
using System.Threading.Tasks;
using Microsoft.UI;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.System;

namespace LiveWatcher;

public sealed partial class MainWindow
{
    private TextBlock Text(string value, double delta = 0, bool subtle = false) => new()
    {
        Text = value, FontSize = Math.Max(11, font + delta),
        FontWeight = delta > 0 ? Microsoft.UI.Text.FontWeights.SemiBold : Microsoft.UI.Text.FontWeights.Normal,
        TextTrimming = TextTrimming.CharacterEllipsis, VerticalAlignment = VerticalAlignment.Center,
        Opacity = subtle ? .7 : 1
    };

    private static StackPanel Stack(params UIElement[] elements)
    {
        var panel = new StackPanel { Spacing = 10 };
        foreach (var child in elements) panel.Children.Add(child);
        return panel;
    }

    private static StackPanel Row(params UIElement[] elements)
    {
        var row = Stack(elements);
        row.Orientation = Orientation.Horizontal;
        row.Spacing = 8;
        return row;
    }

    private static Grid Pair(FrameworkElement left, FrameworkElement right)
    {
        var grid = new Grid { ColumnSpacing = 10 };
        grid.ColumnDefinitions.Add(new ColumnDefinition());
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        Grid.SetColumn(right, 1);
        grid.Children.Add(left);
        grid.Children.Add(right);
        return grid;
    }

    private Button Btn(string label, Func<Task> action, bool primary = false)
    {
        var button = new Button { Content = label };
        if (primary) { button.Background = accent; button.Foreground = new SolidColorBrush(Colors.White); }
        button.Click += (_, _) => Safe(async () =>
        {
            button.IsEnabled = false;
            try { await action(); }
            finally { button.IsEnabled = true; }
        });
        return button;
    }

    private Border Card(UIElement child, int padding = 16) => new()
    {
        Child = child, CornerRadius = new CornerRadius(10), Padding = new Thickness(padding),
        Background = (Brush)Application.Current.Resources["CardBackgroundFillColorDefaultBrush"],
        BorderThickness = new Thickness(1),
        BorderBrush = (Brush)Application.Current.Resources["CardStrokeColorDefaultBrush"]
    };

    private async Task<ContentDialogResult> Dialog(string title, UIElement content, string confirm, string other = "")
    {
        if (dialogOpen) return ContentDialogResult.None;
        dialogOpen = true;
        try
        {
            var dialog = new ContentDialog
            {
                XamlRoot = Root.XamlRoot, Title = title, Content = content, RequestedTheme = Root.ActualTheme,
                PrimaryButtonText = confirm, SecondaryButtonText = other, CloseButtonText = "关闭"
            };
            TransientScrollbars.Attach(dialog);
            return await dialog.ShowAsync();
        }
        finally { dialogOpen = false; }
    }

    private async Task<bool> Confirm(string title, string prompt) =>
        await Dialog(title, new TextBlock { Text = prompt, TextWrapping = TextWrapping.Wrap }, "确认") == ContentDialogResult.Primary;

    private void Empty(string glyph, string title, string hint, Button? action = null)
    {
        var stack = Stack(new FontIcon { Glyph = glyph, FontSize = 46, Foreground = accent, Margin = new Thickness(0,0,0,12) },
            Text(title, 6), Text(hint, 0, true));
        if (action != null) { action.Margin = new Thickness(0,10,0,0); stack.Children.Add(action); }
        foreach (FrameworkElement item in stack.Children) item.HorizontalAlignment = HorizontalAlignment.Center;
        stack.Margin = new Thickness(0, Math.Max(36, Root.ActualHeight * .18), 0, 30);
        Body.Children.Add(stack);
    }

    private async Task Follow()
    {
        var input = new TextBox { Header = "B 站 UID、个人空间或直播间链接", PlaceholderText = "UID 或 https://live.bilibili.com/…" };
        if (await Dialog("添加 UP 主", input, "关注") != ContentDialogResult.Primary) return;
        await Request(new { action = "follow", input = input.Text.Trim() });
        Search.Text = "";
        Nav.SelectedItem = All;
        await Render();
        await Check();
    }

    private static BitmapImage? ImageUrl(string raw, int width)
    {
        if (raw.StartsWith("//")) raw = "https:" + raw;
        if (!Uri.TryCreate(raw, UriKind.Absolute, out var uri) || uri.Scheme is not ("http" or "https")) return null;
        if (uri.Scheme == "http") uri = new UriBuilder(uri) { Scheme = "https", Port = -1 }.Uri;
        return new BitmapImage(uri) { DecodePixelWidth = width };
    }

    private void Dashboard()
    {
        Body.Children.Clear();
        var query = Search.Text.Trim();
        var matches = Channels.Where(channel =>
        {
            var room = channel["room"]!;
            return (page != "live" || room.N("live_status") == 1) &&
                $"{room.Name()} {room.S("title")} {room.N("uid")} {room.N("room_id")}".Contains(query, StringComparison.OrdinalIgnoreCase);
        }).ToArray();
        if (matches.Length == 0)
        {
            if (query.Length > 0) Empty("\uE721", "没有搜索结果", "试试主播昵称、直播标题、UID 或房间号");
            else if (!Channels.Any()) Empty("\uE8F1", "关注第一位 UP 主", "输入 UID 或粘贴 B 站链接，开播时收到提醒。", Btn("添加 UP 主", Follow, true));
            else Empty("\uE714", "暂时没有人开播", "Live Watcher 会继续检测关注的直播间。");
            return;
        }
        var live = matches.Where(IsLive).ToArray();
        var others = matches.Where(c => !IsLive(c)).ToArray();
        if (live.Length > 0) Gallery("正在直播", live, true);
        if (others.Length > 0) Gallery(live.Length == 0 ? "全部关注" : "其他关注", others, false);
    }

    private static bool IsLive(JsonNode channel) => channel["room"]!.N("live_status") == 1;

    private const double Gap = 18;
    private static int Columns(double width, bool live) =>
        Math.Max(1, (int)((width + Gap) / ((live ? 244 : 128) + Gap)));

    private void Gallery(string title, JsonNode[] items, bool live)
    {
        var heading = Row(Text(title, 4), Text(items.Length.ToString(), 3, true));
        if (Body.Children.Count > 0) heading.Margin = new Thickness(0, 8, 0, 0);
        Body.Children.Add(heading);
        int columns = Columns(Body.ActualWidth, live);
        var grid = new Grid { ColumnSpacing = Gap, RowSpacing = live ? 20 : 16 };
        for (int i = 0; i < columns; i++) grid.ColumnDefinitions.Add(new ColumnDefinition());
        for (int i = 0; i < items.Length; i++)
        {
            if (i % columns == 0) grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            var tile = live ? LiveCard(items[i]) : FollowingTile(items[i]);
            Grid.SetRow(tile, i / columns);
            Grid.SetColumn(tile, i % columns);
            grid.Children.Add(tile);
        }
        Body.Children.Add(grid);
    }

    private static PersonPicture Avatar(JsonNode room, int size) => new()
    {
        Width = size, Height = size, DisplayName = room.Name(),
        ProfilePicture = ImageUrl(room.S("face"), size * 2)
    };

    private static readonly Windows.UI.Color LiveColor = ColorHelper.FromArgb(255, 244, 60, 73);

    private Grid SidebarLabel(JsonNode channel)
    {
        var room = channel["room"]!;
        var badges = Row();
        if (!channel.B("alerts")) badges.Children.Add(MutedIcon());
        if (IsLive(channel)) badges.Children.Add(new Border
        {
            Width = 7, Height = 7, CornerRadius = new CornerRadius(4),
            Background = new SolidColorBrush(LiveColor)
        });
        var name = Text(room.Name());
        name.FontSize = 14;
        var label = Pair(name, badges);
        label.Margin = new Thickness(33, 0, 0, 0);
        label.ColumnSpacing = 5;
        var avatar = Avatar(room, 24);
        avatar.HorizontalAlignment = HorizontalAlignment.Left;
        return new Grid { Children = { avatar, label } };
    }

    private static FontIcon MutedIcon()
    {
        var icon = new FontIcon { Glyph = "\uE7ED", FontSize = 13, Opacity = .6 };
        Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(icon, "已关闭提醒");
        return icon;
    }

    private MenuFlyout Actions(JsonNode channel)
    {
        var room = channel["room"]!;
        var menu = new MenuFlyout();
        void Item(string label, Symbol icon, Func<Task> action)
        {
            var item = new MenuFlyoutItem { Text = label, Icon = new SymbolIcon(icon) };
            item.Click += (_, _) => Safe(action);
            menu.Items.Add(item);
        }
        bool onDetail = detailUid == room.N("uid");
        if (!onDetail) Item("主播详情与提醒", Symbol.Contact, () => Details(channel));
        Item("打开直播间", Symbol.Video, () => OpenRoom(room.N("room_id")));
        Item("查看动态", Symbol.World, async () =>
            await Launcher.LaunchUriAsync(new Uri($"https://space.bilibili.com/{room.N("uid")}/dynamic")));
        Item("添加周表", Symbol.Calendar, () => EditFeed(null, room.N("uid")));
        if (onDetail)
        {
            menu.Items.Add(new MenuFlyoutSeparator());
            Item("取消关注", Symbol.Remove, () => Unfollow(room));
        }
        return menu;
    }

    private Button TileButton(JsonNode channel, FrameworkElement content, bool live)
    {
        var room = channel["room"]!;
        var button = new Button
        {
            Content = content, Padding = new Thickness(0), BorderThickness = new Thickness(0),
            Background = new SolidColorBrush(Colors.Transparent), CornerRadius = new CornerRadius(10),
            HorizontalAlignment = HorizontalAlignment.Stretch, HorizontalContentAlignment = HorizontalAlignment.Stretch,
            VerticalAlignment = VerticalAlignment.Top, ContextFlyout = Actions(channel)
        };
        Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(button,
            (live ? "打开直播间 · " : "主播详情 · ") + room.Name());
        button.Click += (_, _) => Safe(() => live ? OpenRoom(room.N("room_id")) : Details(channel));
        return button;
    }

    private Button More(JsonNode channel)
    {
        var button = new Button
        {
            Content = new FontIcon { Glyph = "\uE712", FontSize = 15 },
            Width = 28, Height = 28, Padding = new Thickness(0), BorderThickness = new Thickness(0),
            Background = new SolidColorBrush(Colors.Transparent), CornerRadius = new CornerRadius(14),
            HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top,
            Flyout = Actions(channel)
        };
        string name = channel["room"]!.Name() + "的更多操作";
        ToolTipService.SetToolTip(button, name);
        Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(button, name);
        return button;
    }

    private Grid FollowingTile(JsonNode channel)
    {
        var room = channel["room"]!;
        var name = Text(room.Name(), 1);
        name.TextAlignment = TextAlignment.Center;
        FrameworkElement heading = channel.B("alerts") ? name : Pair(name, MutedIcon());
        heading.HorizontalAlignment = HorizontalAlignment.Center;
        if (heading is Grid nameRow) nameRow.ColumnSpacing = 4;
        var caption = channel.B("unavailable") ? "暂未获取状态" :
            room.N("live_status") == 2 ? "轮播中" : room.S("signature").Trim();
        if (caption.Length == 0) caption = "未开播";
        var summary = Text(caption, -1, true);
        summary.TextAlignment = TextAlignment.Center;
        summary.TextWrapping = TextWrapping.Wrap;
        summary.MaxLines = 2;
        var labels = Stack(heading, summary);
        labels.Spacing = 3;
        var body = Stack(Avatar(room, 84), labels);
        body.Padding = new Thickness(4, 5, 4, 6);
        var tile = TileButton(channel, body, false);
        ToolTipService.SetToolTip(tile, $"{room.Name()}\n{caption}");
        var more = More(channel);
        more.Opacity = 0;
        var container = new Grid { Children = { tile, more } };
        container.PointerEntered += (_, _) => more.Opacity = 1;
        container.PointerExited += (_, _) => more.Opacity = more.FocusState == FocusState.Keyboard ? 1 : 0;
        more.GotFocus += (_, _) => more.Opacity = 1;
        more.LostFocus += (_, _) => more.Opacity = 0;
        return container;
    }

    private Grid LiveCard(JsonNode channel)
    {
        var room = channel["room"]!;
        var preview = LivePreview(channel);
        var title = Text(string.IsNullOrWhiteSpace(room.S("title")) ? $"{room.Name()}的直播间" : room.S("title"), 1);
        title.MaxLines = 2;
        title.TextWrapping = TextWrapping.Wrap;
        var meta = Stack(title, Text(room.Name(), -1, true));
        meta.Margin = new Thickness(44, 0, 30, 0);
        meta.Spacing = 2;
        var avatar = Avatar(room, 34);
        avatar.HorizontalAlignment = HorizontalAlignment.Left;
        avatar.VerticalAlignment = VerticalAlignment.Top;
        var body = Stack(preview, new Grid { Children = { avatar, meta } });
        body.Spacing = 9;
        var tile = TileButton(channel, body, true);
        ToolTipService.SetToolTip(tile, $"打开 {room.Name()} 的直播间\n{title.Text}");
        var more = More(channel);
        var card = new Grid { Children = { tile, more }, VerticalAlignment = VerticalAlignment.Top };
        preview.SizeChanged += (_, e) =>
            more.Margin = new Thickness(0, e.NewSize.Height + body.Spacing, 0, 0);
        return card;
    }

    private Grid LivePreview(JsonNode channel)
    {
        var room = channel["room"]!;
        var picture = new Image { Stretch = Stretch.UniformToFill };
        var preview = new Grid
        {
            Height = 150, Background = new SolidColorBrush(ColorHelper.FromArgb(60, 100, 100, 100)),
            CornerRadius = new CornerRadius(11),
            Children = { new FontIcon { Glyph = "\uE714", Opacity = .5 }, picture }
        };
        var fade = new LinearGradientBrush
        {
            StartPoint = new Windows.Foundation.Point(0, 0), EndPoint = new Windows.Foundation.Point(0, 1),
            GradientStops = {
                new GradientStop { Offset = 0, Color = ColorHelper.FromArgb(0, 0, 0, 0) },
                new GradientStop { Offset = 1, Color = ColorHelper.FromArgb(185, 0, 0, 0) }
            }
        };
        preview.SizeChanged += (_, e) =>
        {
            double height = e.NewSize.Width * 9 / 16;
            if (height > 0 && Math.Abs(preview.Height - height) > .5) preview.Height = height;
        };
        preview.Children.Add(new Border { Background = fade, Height = 58, VerticalAlignment = VerticalAlignment.Bottom });
        TextBlock Overlay(string value)
        {
            var text = Text(value, -2);
            text.FontSize = Math.Clamp(font - 2, 12, 15);
            text.Foreground = new SolidColorBrush(Colors.White);
            text.FontWeight = Microsoft.UI.Text.FontWeights.SemiBold;
            return text;
        }
        var badge = Overlay(channel.B("unavailable") ? "状态未知" : "直播");
        var source = Overlay("封面");
        source.Visibility = Visibility.Collapsed;
        var top = Row(new Border { Child = badge, Background = new SolidColorBrush(LiveColor),
            CornerRadius = new CornerRadius(4), Padding = new Thickness(6, 2, 6, 2) },
            new Border { Child = source, Background = new SolidColorBrush(ColorHelper.FromArgb(165, 0, 0, 0)),
                CornerRadius = new CornerRadius(4) });
        top.VerticalAlignment = VerticalAlignment.Top;
        top.Margin = new Thickness(9);
        preview.Children.Add(top);
        void ShowCover()
        {
            picture.ImageFailed -= OnFrameFailed;
            picture.Source = ImageUrl(room.S("cover"), 720);
            if (picture.Source != null)
            {
                source.Margin = new Thickness(5, 2, 5, 2);
                source.Visibility = Visibility.Visible;
            }
        }
        void OnFrameFailed(object sender, ExceptionRoutedEventArgs e) => ShowCover();
        picture.ImageFailed += OnFrameFailed;
        picture.Source = ImageUrl(room.S("keyframe"), 720);
        if (picture.Source == null) ShowCover();

        var minutes = (DateTimeOffset.Now.ToUnixTimeSeconds() - room.N("live_time")) / 60;
        var area = room.S("area_v2_name");
        if (area.Length == 0) area = room.S("area_v2_parent_name");
        var duration = minutes is >= 0 and < 10080 ? $"已播 {minutes / 60}:{minutes % 60:00}" : "";
        var info = Overlay(string.Join("  ·  ", new[] { area, duration }.Where(s => s.Length > 0)));
        ToolTipService.SetToolTip(info, info.Text);
        var rank = Overlay($"同接 {room["onlineRankCount"]?.ToString() ?? "—"}");
        var viewers = Row(new FontIcon { Glyph = "\uE77B", FontSize = 12, Foreground = rank.Foreground }, rank);
        viewers.Spacing = 4;
        var bottom = Pair(info, new Border { Child = viewers, Background = new SolidColorBrush(ColorHelper.FromArgb(158, 22, 22, 25)),
            CornerRadius = new CornerRadius(12), Padding = new Thickness(8, 3, 8, 3) });
        bottom.VerticalAlignment = VerticalAlignment.Bottom;
        bottom.Margin = new Thickness(10, 0, 8, 8);
        preview.Children.Add(bottom);
        return preview;
    }
}
