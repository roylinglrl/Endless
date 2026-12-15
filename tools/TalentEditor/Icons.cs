using System.IO;
using System.IO.Compression;
using System.Text.Json;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace TalentEditor;

record Icon(string Key, string Label, ImageSource? Picture)
{
    public string Hint => Label + "\n" + Key;
    public bool Matches(string query) => Key.Contains(query,StringComparison.OrdinalIgnoreCase)
        || Label.Contains(query,StringComparison.OrdinalIgnoreCase);
}

class Icons : Dictionary<string, Icon>
{
    static Dictionary<string,string> Labels(Stream stream)
    {
        using (stream) return JsonSerializer.Deserialize<Dictionary<string,string>>(stream) ?? [];
    }

    static Dictionary<string,string> Chinese()
    {
        var home = Environment.GetEnvironmentVariable("GRADLE_USER_HOME") ??
            Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),".gradle");
        var folder = Path.Combine(home,"caches/neoformruntime/assets");
        var indexes = Path.Combine(folder,"indexes");
        if (!Directory.Exists(indexes)) return [];
        foreach (var index in Directory.EnumerateFiles(indexes,"*.json").OrderByDescending(File.GetLastWriteTimeUtc))
        {
            try
            {
                using var doc = JsonDocument.Parse(File.ReadAllBytes(index));
                if (!doc.RootElement.GetProperty("objects").TryGetProperty("minecraft/lang/zh_cn.json",out var file)) continue;
                var hash = file.GetProperty("hash").GetString()!;
                var path = Path.Combine(folder,"objects",hash[..2],hash);
                if (File.Exists(path)) return Labels(File.OpenRead(path));
            }
            catch (Exception e) when (e is IOException or JsonException or KeyNotFoundException) { }
        }
        return [];
    }

    static BitmapSource Decode(Stream stream)
    {
        using (stream)
        {
            using var buffer = new MemoryStream();
            stream.CopyTo(buffer);
            buffer.Position = 0;
            BitmapSource image = BitmapFrame.Create(buffer,BitmapCreateOptions.None,BitmapCacheOption.OnLoad);
            if (image.PixelHeight > image.PixelWidth && image.PixelHeight % image.PixelWidth == 0)
                image = new CroppedBitmap(image,new Int32Rect(0,0,image.PixelWidth,image.PixelWidth));
            image.Freeze();
            return image;
        }
    }

    static string Label(Dictionary<string,string> labels,string domain,string id) =>
        labels.GetValueOrDefault($"item.{domain}.{id}") ?? labels.GetValueOrDefault($"block.{domain}.{id}") ?? id;

    public Icons(string project, Tree tree)
    {
        var assets = Path.Combine(project,"src/main/resources/assets/endless");
        var mod = Labels(File.OpenRead(Path.Combine(assets,"lang/zh_cn.json")));
        var items = Path.Combine(assets,"items");
        foreach (var file in Directory.EnumerateFiles(items,"*.json",SearchOption.AllDirectories))
        {
            var id = Path.GetRelativePath(items,file).Replace('\\','/')[..^5];
            var path = Path.Combine(assets,"textures/item",id+".png");
            if (!File.Exists(path)) continue;
            var key = "endless:"+id;
            this[key] = new(key,Label(mod,"endless",id),Decode(File.OpenRead(path)));
        }
        // Read the developer's local resources in place. The tool ships no game textures.
        var artifacts = Path.Combine(project,"build/moddev/artifacts");
        var jar = Directory.Exists(artifacts) ? Directory.EnumerateFiles(artifacts,"minecraft-patched-*.jar")
            .Where(f=>!f.EndsWith("-sources.jar") && !f.EndsWith("-merged.jar"))
            .OrderByDescending(File.GetLastWriteTimeUtc).FirstOrDefault() : null;
        if (jar != null)
        {
            using var archive = ZipFile.OpenRead(jar);
            var labels = Chinese();
            if (archive.GetEntry("assets/minecraft/lang/en_us.json") is {} language)
                foreach (var pair in Labels(language.Open())) labels.TryAdd(pair.Key,pair.Value);
            const string prefix = "assets/minecraft/items/";
            foreach (var entry in archive.Entries)
            {
                if (!entry.FullName.StartsWith(prefix) || !entry.Name.EndsWith(".json")) continue;
                var id = entry.FullName[prefix.Length..^5];
                var imageId = id switch {
                    "compass" => "compass_16", "clock" => "clock_00", "recovery_compass" => "recovery_compass_16",
                    "crossbow" => "crossbow_standby", "bow" => "bow", "fishing_rod" => "fishing_rod",
                    _ => id
                };
                var png = archive.GetEntry($"assets/minecraft/textures/item/{imageId}.png")
                    ?? archive.GetEntry($"assets/minecraft/textures/block/{id}.png")
                    ?? archive.GetEntry($"assets/minecraft/textures/block/{id}_side.png")
                    ?? archive.GetEntry($"assets/minecraft/textures/block/{id}_top.png");
                if (png == null || id == "air") continue;
                var key = "minecraft:"+id;
                this[key] = new(key,Label(labels,"minecraft",id),Decode(png.Open()));
            }
        }
        foreach (var node in tree.Nodes)
            TryAdd(node.Item,new(node.Item,node.Item.Split(':').Last(),null));
    }
}
