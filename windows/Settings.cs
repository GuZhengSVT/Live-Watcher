using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Threading.Tasks;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.Win32;
using Windows.Security.Cryptography;
using Windows.Security.Cryptography.DataProtection;
using Windows.Storage.Pickers;

namespace LiveWatcher;

public sealed partial class MainWindow
{
    private const string StartupKey = @"Software\Microsoft\Windows\CurrentVersion\Run";

    private void SettingsPage()
    {
        Body.Children.Clear();
        Body.Children.Add(Text("检测与提醒", 3));
        var seconds = new NumberBox { Minimum = 15, Maximum = 3600, Value = Prefs.N("interval"),
            Width = 140, SpinButtonPlacementMode = NumberBoxSpinButtonPlacementMode.Compact };
        var alerts = new CheckBox { Content = "开播提醒", IsChecked = Prefs.B("alerts") };
        var sound = new CheckBox { Content = "通知声音", IsChecked = Prefs.B("sound") };
        var startup = new CheckBox { Content = "登录后自动启动并收起到托盘",
            IsChecked = Registry.CurrentUser.OpenSubKey(StartupKey)?.GetValue("LiveWatcher") != null };
        Body.Children.Add(Card(Stack(Pair(Text("检测间隔（秒）"), seconds), Row(alerts, sound), startup,
            Row(Btn("保存设置", async () =>
            {
                if (double.IsNaN(seconds.Value)) throw new Exception("请输入 15 至 3600 秒。");
                await Request(new { action = "interval", seconds = (int)seconds.Value });
                await Request(new { action = "alerts", enabled = alerts.IsChecked == true });
                await Request(new { action = "sound", enabled = sound.IsChecked == true });
                using var key = Registry.CurrentUser.CreateSubKey(StartupKey);
                if (startup.IsChecked == true) key.SetValue("LiveWatcher", $"\"{Environment.ProcessPath}\" --tray");
                else key.DeleteValue("LiveWatcher", false);
                nextCheck = DateTime.UtcNow.AddSeconds(Prefs.N("interval"));
                Status.Text = "已保存检测与提醒设置";
            }, true), Btn("全局分区规则", () => Rules(null))))));
        Body.Children.Add(Text("外观", 3));
        var appearance = Prefs["appearance"]!;
        string[] modes = ["system", "light", "dark"];
        string[] palettes = ["mint", "white", "black", "claude", "winter"];
        var mode = new ComboBox { ItemsSource = new[] { "跟随系统", "浅色", "深色" }, SelectedIndex = Array.IndexOf(modes, appearance.S("mode")) };
        var palette = new ComboBox { ItemsSource = new[] { "奶绿", "纯白", "纯黑", "Claude", "冬季" }, SelectedIndex = Array.IndexOf(palettes, appearance.S("palette")) };
        var size = new Slider { Minimum = 12, Maximum = 22, Value = font, StepFrequency = 1, Width = 180 };
        Body.Children.Add(Card(Stack(Pair(Text("显示模式"), mode), Pair(Text("配色"), palette), Pair(Text("字号"), size),
            Row(Btn("应用外观", async () =>
            {
                string color = palettes[palette.SelectedIndex];
                string theme = color switch { "white" => "light", "black" => "dark", _ => modes[mode.SelectedIndex] };
                await Request(new { action = "appearance", value = new { mode = theme, palette = color, fontSize = size.Value } });
                ApplyAppearance();
                await Render();
            }, true), Btn("显示 / 隐藏小组件", () => { ToggleWidget(); return Task.CompletedTask; })))));
        Body.Children.Add(Text("配置与同步", 3));
        Body.Children.Add(Card(Stack(Row(Btn("导入配置", () => Backup(true)), Btn("导出配置", () => Backup(false))),
            Text("JSON 配置可与其他平台互通，导入时合并关注和周表。", -1, true))));
        DavSettings();
        Body.Children.Add(Text("Live Watcher  1.0.6.2   ·   Windows x64   ·   GPL-3.0-or-later", -2, true));
    }

    private async Task Rules(long? uid)
    {
        var areas = (await Request(new { action = "areas" }))!.AsArray();
        var rules = (await Request(new { action = "rules", uid }))!;
        var selectors = new List<(int? Group, int? Sub, CheckBox Box, bool Initial)>();
        CheckBox Make(string title, int? group, int? sub, bool initial)
        {
            var box = new CheckBox { Content = title, IsChecked = initial };
            selectors.Add((group, sub, box, initial));
            return box;
        }
        bool allowed = rules.B("defaultAllowed");
        var panel = Stack(Make("默认允许提醒", null, null, allowed));
        foreach (var area in areas.OfType<JsonNode>())
        {
            int id = (int)area.N("id");
            bool main = rules["groups"]![id.ToString()]?.GetValue<bool>() ?? allowed;
            var parent = Make(area.S("name"), id, null, main);
            var children = Stack();
            foreach (var child in area["children"]!.AsArray().OfType<JsonNode>())
            {
                int sub = (int)child.N("id");
                var initial = rules["subgroups"]![id.ToString()]?[sub.ToString()]?.GetValue<bool>() ?? main;
                children.Children.Add(Make(child.S("name"), id, sub, initial));
            }
            parent.Click += (_, _) => { foreach (CheckBox c in children.Children) c.IsChecked = parent.IsChecked; };
            panel.Children.Add(new Expander { Header = parent, Content = children, HorizontalAlignment = HorizontalAlignment.Stretch });
        }
        var result = await Dialog(uid == null ? "全局分区提醒" : "主播分区提醒",
            new ScrollViewer { MaxHeight = 380, Content = panel }, "保存", uid == null ? "恢复默认" : "跟随全局");
        if (result == ContentDialogResult.Secondary)
            await Request(new { action = uid == null ? "resetRules" : "inheritRules", uid });
        if (result != ContentDialogResult.Primary) return;
        var changed = new HashSet<int>();
        foreach (var (group, sub, box, initial) in selectors)
        {
            bool enabled = box.IsChecked == true;
            if (enabled == initial && !(sub != null && changed.Contains(group!.Value))) continue;
            if (group != null && sub == null) changed.Add(group.Value);
            await Request(new { action = "rule", uid, group, subgroup = sub, allowed = enabled });
        }
    }

    private async Task Backup(bool import)
    {
        string[] scopes = ["followed", "channelReminders", "detection", "appearance", "schedules"];
        string[] labels = ["关注的主播", "主播单独提醒", "全局检测与提醒", "软件外观", "周表订阅与时间线显示"];
        string? backup = null;
        if (import)
        {
            var picker = new FileOpenPicker();
            picker.FileTypeFilter.Add(".json");
            WinRT.Interop.InitializeWithWindow.Initialize(picker, hwnd);
            var file = await picker.PickSingleFileAsync();
            if (file == null) return;
            backup = await File.ReadAllTextAsync(file.Path);
            var info = await Request(new { action = "inspectBackup", backup });
            scopes = info!["scopes"]!.AsArray().Select(n => n!.ToString()).ToArray();
        }
        string[] keys = ["followed", "channelReminders", "detection", "appearance", "schedules"];
        var boxes = scopes.Select(key => new CheckBox { Content = labels[Array.IndexOf(keys, key)], IsChecked = true, Tag = key }).ToArray();
        if (await Dialog(import ? "合并配置" : "导出配置", Stack(boxes), "继续") != ContentDialogResult.Primary) return;
        scopes = boxes.Where(b => b.IsChecked == true).Select(b => (string)b.Tag).ToArray();
        if (scopes.Length == 0) return;
        if (import)
        {
            await Request(new { action = "import", backup, scopes });
            ApplyAppearance();
            await Render();
            nextCheck = DateTime.MinValue;
            Status.Text = "配置已导入";
        }
        else
        {
            var picker = new FileSavePicker { SuggestedFileName = "LiveWatcher-config" };
            picker.FileTypeChoices.Add("JSON", new List<string> { ".json" });
            WinRT.Interop.InitializeWithWindow.Initialize(picker, hwnd);
            var file = await picker.PickSaveFileAsync();
            if (file == null) return;
            var result = await Request(new { action = "export", scopes });
            await File.WriteAllTextAsync(file.Path, result!.ToString());
            Status.Text = "配置已导出";
        }
    }

    private sealed record Connection(string Address, string Username, bool Automatic, string Secret);
    private static readonly string ConnectionPath = Path.Combine(Core.DirectoryPath, "connection.json");

    private static Connection? ReadConnection() => File.Exists(ConnectionPath)
        ? JsonSerializer.Deserialize<Connection>(File.ReadAllText(ConnectionPath)) : null;

    private void DavSettings()
    {
        var saved = ReadConnection();
        var address = new TextBox { Header = "WebDAV 目录或 JSON 地址", PlaceholderText = "https://…", Text = saved?.Address ?? "" };
        var user = new TextBox { Header = "用户名", Text = saved?.Username ?? "" };
        var password = new PasswordBox { Header = "应用密码", PlaceholderText = saved?.Secret.Length > 0 ? "已保存在本机，留空沿用" : "仅保存在本机" };
        var auto = new CheckBox { Content = "每 5 分钟自动同步", IsChecked = saved?.Automatic == true };
        async Task Run(string operation)
        {
            var endpoint = address.Text.Trim();
            var account = user.Text.Trim();
            if (operation == "Download" && !await Confirm("下载远端", "这会替换本机的关注、提醒、外观和周表。")) return;
            if (operation == "Upload" && !await Confirm("上传本机", "这会用本机配置覆盖远端文件。")) return;
            if (endpoint.StartsWith("http://", StringComparison.OrdinalIgnoreCase) &&
                !await Confirm("使用明文 HTTP", "账号、密码和配置将以明文传输。仍要继续吗？")) return;
            string secret = saved?.Address == endpoint && saved.Username == account ? saved.Secret : "";
            if (password.Password.Length > 0)
            {
                var bytes = CryptographicBuffer.ConvertStringToBinary(password.Password, BinaryStringEncoding.Utf8);
                secret = CryptographicBuffer.EncodeToBase64String(await new DataProtectionProvider("LOCAL=user").ProtectAsync(bytes));
            }
            var current = new Connection(endpoint, account, auto.IsChecked == true, secret);
            await Sync(current, operation, true);
            saved = current;
            password.Password = "";
            password.PlaceholderText = secret.Length > 0 ? "已保存在本机，留空沿用" : "仅保存在本机";
        }
        Body.Children.Add(Card(Stack(address, user, password, auto,
            Row(Btn("保存", () => Run("Save")), Btn("立即同步", () => Run("Sync"), true),
                Btn("下载远端", () => Run("Download")), Btn("上传本机", () => Run("Upload"))),
            Btn("清除连接", async () =>
            {
                if (!await Confirm("清除连接", "移除本机 WebDAV 地址和密码，保留本机及远端配置。")) return;
                File.Delete(ConnectionPath);
                File.Delete(Path.Combine(Core.DirectoryPath, "webdav-state.json"));
                await Render();
            }))));
    }

    private async Task Sync(Connection connection, string operation, bool manual)
    {
        string password = "";
        if (connection.Secret.Length > 0)
        {
            var bytes = await new DataProtectionProvider().UnprotectAsync(CryptographicBuffer.DecodeFromBase64String(connection.Secret));
            password = CryptographicBuffer.ConvertBinaryToString(BinaryStringEncoding.Utf8, bytes);
        }
        var account = new { address = connection.Address, username = connection.Username, automatic = connection.Automatic };
        var result = await Request(new { action = "webDav", operation, account, password });
        if (manual)
        {
            var temp = ConnectionPath + ".tmp";
            await File.WriteAllTextAsync(temp, JsonSerializer.Serialize(connection));
            File.Move(temp, ConnectionPath, true);
        }
        if (operation != "Save")
        {
            ApplyAppearance();
            if (page != "settings" || manual) await Render();
        }
        if (manual) Status.Text = result?.ToString() ?? "WebDAV 连接已保存";
    }
}
