using System;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Media;

namespace LiveWatcher;

internal static class TransientScrollbars
{
    // Keep the native templates, including their thumb, drag and keyboard behavior.
    public static void Attach(FrameworkElement root)
    {
        root.Loaded += OnLoaded;
    }

    private static void OnLoaded(object sender, RoutedEventArgs e)
    {
        var root = (FrameworkElement)sender;
        root.Loaded -= OnLoaded;
        Visit(root);
    }

    private static void Visit(DependencyObject node)
    {
        if (node is ScrollBar bar)
        {
            var idle = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(650) };
            bar.Opacity = 0;
            bar.ValueChanged += (_, _) =>
            {
                bar.Opacity = 1;
                idle.Stop();
                idle.Start();
            };
            idle.Tick += (_, _) =>
            {
                idle.Stop();
                bar.Opacity = 0;
            };
            return;
        }
        for (int i = 0; i < VisualTreeHelper.GetChildrenCount(node); i++)
            Visit(VisualTreeHelper.GetChild(node, i));
    }
}
