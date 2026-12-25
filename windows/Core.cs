using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Threading;
using System.Threading.Tasks;

namespace LiveWatcher;

internal static class Core
{
    public static readonly string DirectoryPath = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "LiveWatcher");
    private static readonly SemaphoreSlim Gate = new(1);

    [DllImport("livewatcher_windows", CallingConvention = CallingConvention.Cdecl)]
    private static extern IntPtr lw_call([MarshalAs(UnmanagedType.LPUTF8Str)] string directory,
        [MarshalAs(UnmanagedType.LPUTF8Str)] string payload);
    [DllImport("livewatcher_windows", CallingConvention = CallingConvention.Cdecl)]
    private static extern void lw_free(IntPtr result);

    public static async Task<JsonNode> Call(object command)
    {
        await Gate.WaitAsync();
        try
        {
            return await Task.Run(() =>
            {
                Directory.CreateDirectory(DirectoryPath);
                var ptr = lw_call(DirectoryPath, JsonSerializer.Serialize(command));
                if (ptr == IntPtr.Zero) throw new InvalidOperationException("核心调用失败。");
                try
                {
                    var response = JsonNode.Parse(Marshal.PtrToStringUTF8(ptr)!)!;
                    if (response["error"] is JsonNode error) throw new InvalidOperationException(error.ToString());
                    return response;
                }
                finally { lw_free(ptr); }
            });
        }
        finally { Gate.Release(); }
    }

    public static string S(this JsonNode n, string key) => n[key]?.ToString() ?? "";
    public static long N(this JsonNode n, string key) => n[key]?.GetValue<long>() ?? 0;
    public static bool B(this JsonNode n, string key) => n[key]?.GetValue<bool>() ?? false;
    public static string Name(this JsonNode room) => string.IsNullOrWhiteSpace(room.S("uname"))
        ? $"UID {room.N("uid")}" : room.S("uname");
    public static string Zone => TimeZoneInfo.TryConvertWindowsIdToIanaId(TimeZoneInfo.Local.Id, out var zone)
        ? zone : "Asia/Shanghai";
}
