using System;
using System.IO;
using System.Threading;
using Microsoft.UI.Xaml;

namespace LiveWatcher;

public partial class App : Application
{
    private MainWindow? window;
    private EventWaitHandle? signal;
    private RegisteredWaitHandle? listener;

    public App()
    {
        InitializeComponent();
        UnhandledException += (_, e) => Log(e.Exception);
    }

    internal static void Log(Exception error)
    {
        try
        {
            Directory.CreateDirectory(Core.DirectoryPath);
            File.WriteAllText(Path.Combine(Core.DirectoryPath, "last-error.txt"),
                $"{DateTime.Now:u}\n{error.GetType()} 0x{error.HResult:X8}\n{error.StackTrace}");
        }
        catch { }
    }

    protected override void OnLaunched(LaunchActivatedEventArgs args)
    {
        signal = new EventWaitHandle(false, EventResetMode.AutoReset, @"Local\LiveWatcher.Desktop", out bool first);
        if (!first)
        {
            signal.Set();
            Exit();
            return;
        }
        try
        {
            window = new MainWindow();
            var queue = window.DispatcherQueue;
            listener = ThreadPool.RegisterWaitForSingleObject(signal, (_, _) =>
                queue.TryEnqueue(window.ShowMain), null, Timeout.Infinite, false);
            window.Closed += (_, _) => { listener.Unregister(null); signal.Dispose(); };
            window.Activate();
        }
        catch (Exception e) { Log(e); throw; }
    }
}
