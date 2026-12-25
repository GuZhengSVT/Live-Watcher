using System;
using System.Runtime.InteropServices;

namespace LiveWatcher;

// Keep a single shell icon attached to the WinUI window, including after Explorer restarts.
internal sealed class Tray : IDisposable
{
    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    private struct IconData
    {
        public int Size;
        public nint Window;
        public uint Id, Flags, Message;
        public nint Icon;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 128)] public string Tip;
        public uint State, StateMask;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 256)] public string Text;
        public uint Version;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 64)] public string Title;
        public uint InfoFlags;
        public Guid Guid;
        public nint BalloonIcon;
    }

    private delegate nint Callback(nint window, uint msg, nuint wp, nint lp, nuint id, nuint data);
    [DllImport("comctl32")] private static extern bool SetWindowSubclass(nint hwnd, Callback cb, nuint id, nuint data);
    [DllImport("comctl32")] private static extern bool RemoveWindowSubclass(nint hwnd, Callback cb, nuint id);
    [DllImport("comctl32")] private static extern nint DefSubclassProc(nint hwnd, uint message, nuint wp, nint lp);
    [DllImport("shell32", CharSet = CharSet.Unicode)] private static extern bool Shell_NotifyIcon(uint op, ref IconData data);
    [DllImport("user32", CharSet = CharSet.Unicode)] private static extern uint RegisterWindowMessage(string message);
    [DllImport("user32", CharSet = CharSet.Unicode)] private static extern nint LoadImage(nint instance, string path, uint type, int w, int h, uint flags);
    [DllImport("user32")] private static extern bool DestroyIcon(nint icon);
    [DllImport("user32")] private static extern uint GetDpiForWindow(nint hwnd);
    [DllImport("user32")] private static extern int GetSystemMetricsForDpi(int index, uint dpi);
    [DllImport("user32")] private static extern nint CreatePopupMenu();
    [DllImport("user32", CharSet = CharSet.Unicode)] private static extern bool AppendMenu(nint menu, uint flags, nuint id, string title);
    [DllImport("user32")] private static extern int TrackPopupMenu(nint menu, uint flags, int x, int y, int reserved, nint hwnd, nint rect);
    [DllImport("user32")] private static extern bool GetCursorPos(out System.Drawing.Point point);
    [DllImport("user32")] private static extern bool DestroyMenu(nint menu);
    [DllImport("user32")] internal static extern bool SetForegroundWindow(nint hwnd);

    private readonly Callback callback;
    private readonly uint restarted = RegisterWindowMessage("TaskbarCreated");
    private IconData data;
    private readonly Action<int> dispatch;
    public bool Available { get; private set; }

    public Tray(nint window, string icon, Action<int> dispatch)
    {
        this.dispatch = dispatch;
        int size = GetSystemMetricsForDpi(49 /* SM_CXSMICON */, GetDpiForWindow(window));
        data = new IconData { Size = Marshal.SizeOf<IconData>(), Window = window, Id = 1,
            Icon = LoadImage(0, icon, 1, size, size, 0x10), Message = 0x8123, Tip = "Live Watcher" };
        callback = Handle;
        if (data.Icon != 0 && SetWindowSubclass(window, callback, 1, 0)) Register();
    }

    private void Register()
    {
        data.Flags = 7;
        Available = Shell_NotifyIcon(0, ref data);
    }

    public void Notify(string name, string title, bool sound)
    {
        data.Flags = 16;
        data.Title = $"{name} 开播了";
        data.Text = string.IsNullOrWhiteSpace(title) ? "点击查看直播间" : title;
        data.InfoFlags = sound ? 1u : 17u;
        Shell_NotifyIcon(1, ref data);
    }

    private nint Handle(nint hwnd, uint msg, nuint wp, nint lp, nuint id, nuint user)
    {
        if (msg == restarted) Register();
        if (msg != data.Message) return DefSubclassProc(hwnd, msg, wp, lp);
        if (lp == 0x202) dispatch(1);
        if (lp == 0x405) dispatch(6);
        if (lp == 0x205)
        {
            var menu = CreatePopupMenu();
            string[] labels = ["打开 Live Watcher", "立即检测", "显示 / 隐藏小组件", "设置", "退出"];
            for (int i = 0; i < labels.Length; i++) AppendMenu(menu, 0, (nuint)i + 1, labels[i]);
            GetCursorPos(out var point);
            SetForegroundWindow(hwnd);
            var choice = TrackPopupMenu(menu, 0x102, point.X, point.Y, 0, hwnd, 0);
            DestroyMenu(menu);
            if (choice > 0) dispatch(choice);
        }
        return 0;
    }

    public void Dispose()
    {
        Shell_NotifyIcon(2, ref data);
        RemoveWindowSubclass(data.Window, callback, 1);
        DestroyIcon(data.Icon);
    }
}
