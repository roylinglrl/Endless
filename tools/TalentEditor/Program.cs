using System.IO;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace TalentEditor;

static class Program
{
    [STAThread]
    static int Main(string[] args)
    {
        bool check=args.SequenceEqual(new[]{"--check"});
        try
        {
            var app=new Application();
            var root=new DirectoryInfo(AppContext.BaseDirectory);
            while (root!=null && !File.Exists(Path.Combine(root.FullName,Document.Relative))) root=root.Parent;
            if (root==null) throw new FileNotFoundException("找不到项目中的 "+Document.Relative);
            var doc=new Document(root.FullName);
            var icons=new Icons(root.FullName,doc.Data);
            if (check)
            {
                var qa=Path.Combine(root.FullName,".gradle","talent-editor-qa",DateTime.UtcNow.ToString("yyyyMMdd-HHmmss-fff"));
                Directory.CreateDirectory(Path.GetDirectoryName(Path.Combine(qa,Document.Relative))!);
                File.Copy(Path.Combine(root.FullName,Document.Relative),Path.Combine(qa,Document.Relative));
                new MainWindow(new Document(qa),icons).Check(qa);
                return 0;
            }
            var window=new MainWindow(doc,icons);
            if (SystemParameters.WorkArea.Width<=window.Width || SystemParameters.WorkArea.Height<=window.Height)
                window.WindowState=WindowState.Maximized;
            return app.Run(window);
        }
        catch (Exception e)
        {
            if (check) Console.Error.WriteLine(e);
            else MessageBox.Show(e.Message,"无法打开天赋树",MessageBoxButton.OK,MessageBoxImage.Error);
            return 1;
        }
    }
}

public partial class MainWindow
{
    internal void Check(string qa)
    {
        void Assert(bool ok,string detail)
        {
            if (!ok) throw new Exception(detail);
        }
        void Render(string name)
        {
            var root=(FrameworkElement)Content;
            root.Measure(new(1350,800));
            root.Arrange(new Rect(0,0,1350,800));
            root.UpdateLayout();
            var bitmap=new RenderTargetBitmap(1350,800,96,96,PixelFormats.Pbgra32);
            bitmap.Render(root);
            var encoder=new PngBitmapEncoder();
            encoder.Frames.Add(BitmapFrame.Create(bitmap));
            using var stream=File.Create(Path.Combine(qa,name+".png"));
            encoder.Save(stream);
        }
        var before=Data;
        var file=Path.Combine(qa,Document.Relative);
        var bytes=File.ReadAllBytes(file);
        var missing=Data.Nodes.Select(n=>n.Item).Distinct().Where(key=>icons[key].Picture==null);
        Console.WriteLine($"QA {qa}, icons {icons.Count}, missing: {string.Join(", ",missing)}");
        Console.WriteLine($"Chinese: {icons["minecraft:bread"].Label}, {icons["endless:gold_coin"].Label}");
        Render("initial");
        var e=new RoutedEventArgs();
        SelectResults(this,e);
        Assert(Selection.Count==before.Nodes.Length && Results.SelectedItems.Count==Selection.Count,"Select all");
        Choices.SelectedItem=icons["minecraft:bread"];
        Assign(this,e);
        Assert(Data.Nodes.All(n=>n.Item=="minecraft:bread"),"Full-tree assignment");
        Undo(this,e);
        Assert(Data==before && !doc.Dirty,"Full-tree undo");
        BranchFilter.SelectedIndex=5;
        Assert(Selection.SetEquals(before.Nodes.Where(n=>n.Branch==4).Select(n=>n.Id)),"Branch filter");
        int first=Selection.GroupBy(i=>Data.Index[i].Item).MaxBy(g=>g.Count())!.First();
        Choose([first],true);
        SameIcon(this,e);
        var group=Selection.ToHashSet();
        Assert(group.Count>1 && group.All(i=>Data.Index[i].Branch==4 && Data.Index[i].Item==Data.Index[first].Item),"Same icon");
        var target=Data.Index[first].Item=="endless:gold_coin" ? "minecraft:emerald" : "endless:gold_coin";
        IconQuery.Text=icons[target].Label;
        Choices.SelectedItem=icons[target];
        Assert(AssignBtn.IsEnabled,"Batch apply enabled");
        Render("batch");
        Assign(this,e);
        Assert(doc.Dirty && Data.Nodes.All(n=>n==(group.Contains(n.Id) ? before.Index[n.Id] with { Item=target } : before.Index[n.Id])),"Only item changed");
        Undo(this,e);
        Assert(!doc.Dirty && Data==before,"Undo");
        Redo(this,e);
        var backup=doc.Save();
        Assert(bytes.SequenceEqual(File.ReadAllBytes(backup)),"Backup");
        var reload=new Document(qa);
        Assert(reload.Data.Nodes.SequenceEqual(Data.Nodes) && reload.Data.Links.SequenceEqual(Data.Links),"Round trip");
        Console.WriteLine($"PASS batch {group.Count}, undo, redo, backup, round trip {Data.Nodes.Length} nodes {Data.Links.Length} edges");
        Reset(this,e);
        Choose([first],true);
        ShowEdit(this,e);
        Render("properties");
        NameBox.Text="中文属性测试";
        Edit(this,e);
        Assert(Data.Index[first].Name=="中文属性测试","Edit");
        if (Data.Nodes.Length<Tree.Limit)
        {
            Add(this,e);
            Data.Validate();
            Choose([first,doc.MaxId],true);
            Link(this,e);
            try { Data.Validate(); throw new Exception("Disconnected tree accepted"); }
            catch (InvalidDataException) { }
            Link(this,e);
            Data.Validate();
        }
        File.AppendAllText(file," ");
        try { doc.Save(); throw new Exception("External edit overwritten"); }
        catch (IOException) { }
        File.WriteAllText(file,reload.Data.Export(File.ReadAllText(file).Contains("\r\n") ? "\r\n" : "\n"));
        Console.WriteLine("PASS properties, links, connectivity and external-edit protection");
    }
}
