using System.ComponentModel;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;

namespace TalentEditor;

public class NodeList : ListBox
{
    public void SetRows(object[] rows) => SetSelectedItems(rows);
}

public partial class MainWindow : Window
{
    static readonly string[] branches = ["战利品与探索","食物与药水","法术与卷轴","材料与锻造","商人与金币"];
    static readonly int[] sizes = [30,60,110];
    readonly Document doc;
    readonly Icons icons;
    Tree Data => doc.Data;
    HashSet<int> Selection => Canvas.Selected;
    bool ready, syncing, filling, pending;
    HashSet<string> displayedItems = [];
    record Row(Node Node, Icon Icon)
    {
        public string Number => "#" + Node.Id;
        public string Title => Node.Name;
        public ImageSource? Picture => Icon.Picture;
        public string Hint => Node.Name + "\n" + Node.Effect + "\n" + Node.Item;
    }

    internal MainWindow(Document document, Icons library)
    {
        InitializeComponent();
        doc=document;
        icons=library;
        BranchFilter.ItemsSource = new []{"全部分支"}.Concat(branches);
        SizeFilter.ItemsSource = new []{"全部尺寸","小节点","中节点","大节点"};
        BranchBox.ItemsSource = new []{"保持原分支"}.Concat(branches);
        SizeBox.ItemsSource = new []{"保持原尺寸","小节点","中节点","大节点"};
        SourceFilter.ItemsSource = new []{"常用图标 · 全库搜索","本模组","原版物品","全部物品"};
        BranchFilter.SelectedIndex=SizeFilter.SelectedIndex=SourceFilter.SelectedIndex=0;
        Canvas.Icons=icons;
        Canvas.Select=ids=>Choose(ids,true);
        Canvas.PreviewMouseDown+=(_,e)=>e.Handled=!Commit();
        Canvas.MoveNodes=tree=>Change(tree);
        Canvas.ScaleChanged=label=>ScaleText.Text=label;
        foreach (var box in new[]{NameBox,EffectBox,XBox,YBox})
            box.TextChanged+=PropertyChanged;
        BranchBox.SelectionChanged+=PropertyChanged;
        SizeBox.SelectionChanged+=PropertyChanged;
        PreviewKeyDown+=Shortcuts;
        Closing+=CheckClose;
        ready=true;
        Canvas.Selected=[Tree.Root];
        RefreshTree();
        Canvas.Home();
        ShowIcons(this,new RoutedEventArgs());
        if (!library.ContainsKey("minecraft:bread") || library["minecraft:bread"].Picture==null)
            Status.Text="未找到原版资源，请先构建游戏项目";
    }

    void UpdateState()
    {
        bool dirty=doc.Dirty || pending;
        Title=(dirty ? "* " : "")+"天赋树编辑器  ·  expedition.tsv";
        SaveBtn.IsEnabled=dirty;
        UndoBtn.IsEnabled=doc.CanUndo || pending;
        RedoBtn.IsEnabled=doc.CanRedo && !pending;
        Status.Text=dirty ? "尚未保存" : "已与文件同步";
        Counts.Text=$"{Data.Nodes.Length} 个节点   ·   {Data.Links.Length} 条连线   ·   已选 {Selection.Count} 个";
    }

    void RefreshTree()
    {
        Canvas.Data=Data;
        FilterNodes();
        UpdateSelection(true);
        var used=Data.Nodes.Select(n=>n.Item).ToHashSet();
        if (!displayedItems.SetEquals(used))
        {
            displayedItems=used;
            FilterIcons();
        }
    }

    void FilterNodes()
    {
        var query=Query.Text.Trim();
        QueryHint.Visibility=query.Length==0 ? Visibility.Visible : Visibility.Hidden;
        bool Matches(Node n) =>
            (BranchFilter.SelectedIndex==0 || n.Branch==BranchFilter.SelectedIndex-1) &&
            (SizeFilter.SelectedIndex==0 || n.Size==sizes[SizeFilter.SelectedIndex-1]) &&
            (query.StartsWith('#') ? n.Id.ToString()==query[1..] :
                n.Name.Contains(query,StringComparison.OrdinalIgnoreCase) || n.Effect.Contains(query,StringComparison.OrdinalIgnoreCase)
                || icons[n.Item].Matches(query) || n.Id.ToString()==query);
        var list=Data.Nodes.Where(Matches).Select(n=>new Row(n,icons[n.Item])).ToArray();
        Canvas.Matches=list.Select(r=>r.Node.Id).ToHashSet();
        AllMatches.Content=$"全选筛选结果  ·  {list.Length}";
        AllMatches.IsEnabled=list.Length>0;
        syncing=true;
        Results.ItemsSource=list;
        syncing=false;
    }

    void FilterChanged(object sender,RoutedEventArgs e)
    {
        if (!ready || !Commit()) return;
        FilterNodes();
        Canvas.Selected=Selection.Intersect(Canvas.Matches).ToHashSet();
        UpdateSelection(true);
    }
    void Reset(object sender,RoutedEventArgs e)
    {
        Query.Clear();
        BranchFilter.SelectedIndex=SizeFilter.SelectedIndex=0;
    }

    void SyncList()
    {
        syncing=true;
        var selected=((Row[])Results.ItemsSource).Where(row=>Selection.Contains(row.Node.Id)).ToArray();
        Results.SetRows(selected);
        if (selected.Length>0) Results.ScrollIntoView(selected[0]);
        syncing=false;
    }

    void Choose(HashSet<int> ids,bool sync)
    {
        sync |= pending;
        if (!Commit()) { SyncList(); return; }
        Canvas.Selected=ids;
        UpdateSelection(sync);
    }

    void UpdateSelection(bool sync)
    {
        Canvas.InvalidateVisual();
        if (sync) SyncList();
        filling=true;
        var nodes=Selection.Select(i=>Data.Index[i]).ToArray();
        int count=nodes.Length;
        var first=nodes.FirstOrDefault();
        bool single=count==1, any=count>0;
        bool same=any && nodes.All(n=>n.Item==first!.Item);
        var old=same ? icons[first!.Item] : null;
        SelectionTitle.Text=$"已选 {count} 个节点";
        OldName.Text=single ? $"#{first!.Id}   {first.Name}" : (any ? old?.Label ?? "多种图标" : "未选中节点");
        OldIcon.Source=old?.Picture;
        OldKey.Text=old?.Key ?? (any ? $"共 {nodes.Select(n=>n.Item).Distinct().Count()} 种物品" : "—");
        OldKey.ToolTip=old?.Hint;
        FrameBtn.IsEnabled=ApplyBtn.IsEnabled=any;
        SameBtn.IsEnabled=same;
        Single.Visibility=single ? Visibility.Visible : Visibility.Collapsed;
        NameBox.Text=single ? first!.Name : "";
        EffectBox.Text=single ? first!.Effect : "";
        XBox.Text=single ? first!.X.ToString() : "";
        YBox.Text=single ? first!.Y.ToString() : "";
        BranchBox.IsEnabled=any && !Selection.Contains(Tree.Root);
        SizeBox.IsEnabled=any;
        BranchBox.SelectedIndex=BranchBox.IsEnabled && nodes.All(n=>n.Branch==first!.Branch) ? first!.Branch+1 : 0;
        SizeBox.SelectedIndex=any && nodes.All(n=>n.Size==first!.Size) ? Array.IndexOf(sizes,first!.Size)+1 : 0;
        LinkBtn.IsEnabled=count==2;
        LinkBtn.Content=count==2 && Data.Links.Contains(Edge.Between(nodes[0].Id,nodes[1].Id)) ? "断开两个节点" : "连接两个节点";
        DeleteBtn.IsEnabled=any && !Selection.Contains(Tree.Root);
        AddBtn.IsEnabled=single && Data.Nodes.Length<Tree.Limit;
        pending=filling=false;
        UpdateIcon();
        UpdateState();
    }

    void ListChanged(object sender,SelectionChangedEventArgs e)
    {
        if (!ready || syncing) return;
        var ids=Results.SelectedItems.Cast<Row>().Select(r=>r.Node.Id).ToHashSet();
        Choose(ids,false);
        if (ids.Count==1) Canvas.Frame(ids);
    }

    void SelectResults(object sender,RoutedEventArgs e)
    {
        Choose(Canvas.Matches.ToHashSet(),true);
        Canvas.Frame(Selection);
    }

    void SameIcon(object sender,RoutedEventArgs e)
    {
        if (!Commit() || Selection.Count==0) return;
        string key=Data.Index[Selection.First()].Item;
        Choose(Canvas.Matches.Where(i=>Data.Index[i].Item==key).ToHashSet(),true);
        Canvas.Frame(Selection);
    }

    void FilterIcons()
    {
        var current=(Choices.SelectedItem as Icon)?.Key;
        var query=IconQuery.Text.Trim();
        IconHint.Visibility=query.Length==0 ? Visibility.Visible : Visibility.Hidden;
        var used=displayedItems;
        bool source(Icon item) => SourceFilter.SelectedIndex switch
        {
            0 => query.Length>0 || used.Contains(item.Key),
            1 => item.Key.StartsWith("endless:"),
            2 => item.Key.StartsWith("minecraft:"),
            _ => true
        };
        var list=icons.Values.Where(i=>i.Picture!=null && source(i) && i.Matches(query))
            .OrderByDescending(i=>used.Contains(i.Key)).ThenBy(i=>i.Key,StringComparer.Ordinal).ToArray();
        IconCount.Text=SourceFilter.SelectedIndex==0 && query.Length>0 ? $"全库匹配 {list.Length}" : $"{list.Length} 个图标";
        Choices.ItemsSource=list;
        Choices.SelectedItem=list.FirstOrDefault(i=>i.Key==current);
        if (Choices.SelectedItem != null) Choices.ScrollIntoView(Choices.SelectedItem);
        else if (list.Length>0) Choices.ScrollIntoView(list[0]);
        UpdateIcon();
    }

    void UpdateIcon()
    {
        var item=Choices.SelectedItem as Icon;
        NewName.Text=item?.Label ?? "未选择替换图标";
        NewKey.Text=item?.Key ?? "—";
        NewKey.ToolTip=item?.Key;
        NewIcon.Source=item?.Picture;
        int count=item==null ? 0 : Selection.Count(id=>Data.Index[id].Item!=item.Key);
        AssignBtn.IsEnabled=count>0;
        AssignBtn.Content=count>0 ? $"应用到 {count} 个节点" :
            item!=null && Selection.Count>0 ? "所选节点已使用此图标" : "应用图标";
    }

    void IconFilterChanged(object sender,RoutedEventArgs e)
    {
        if (ready) FilterIcons();
    }
    void IconChanged(object sender,SelectionChangedEventArgs e)
    {
        if (ready) UpdateIcon();
    }
    void Assign(object sender,RoutedEventArgs e)
    {
        if (Choices.SelectedItem is Icon item && Commit())
            Change(Data.Change(Selection,n=>n with { Item=item.Key }));
    }

    void ShowIcons(object sender,RoutedEventArgs e)
    {
        if (!Commit()) return;
        IconTab.Style=(Style)FindResource("Primary");
        EditTab.Style=(Style)FindResource(typeof(Button));
        Gallery.Visibility=Visibility.Visible;
        PropertiesPanel.Visibility=Visibility.Collapsed;
    }
    void ShowEdit(object sender,RoutedEventArgs e)
    {
        EditTab.Style=(Style)FindResource("Primary");
        IconTab.Style=(Style)FindResource(typeof(Button));
        PropertiesPanel.Visibility=Visibility.Visible;
        Gallery.Visibility=Visibility.Collapsed;
    }

    void PropertyChanged(object sender,RoutedEventArgs e)
    {
        if (filling || !ready) return;
        pending=true;
        UpdateState();
    }

    bool Commit()
    {
        if (!pending) return true;
        int x=0,y=0;
        var name=NameBox.Text.Trim();
        var effect=EffectBox.Text.Trim();
        if (Selection.Count==1 &&
            (!int.TryParse(XBox.Text,out x) || !int.TryParse(YBox.Text,out y) ||
             x is < -2320 or > 2320 || y is < -2320 or > 2320 ||
             name.Length==0 || effect.Length==0 || (name+effect).IndexOfAny(['\t','\r','\n'])>=0))
        {
            Status.Text="请填写名称、效果和 ±2320 内的整数坐标";
            return false;
        }
        var edited=Data.Change(Selection,n=>
        {
            if (Selection.Count==1) n=n with { Name=name,Effect=effect,X=x,Y=y };
            if (BranchBox.IsEnabled && BranchBox.SelectedIndex>0) n=n with { Branch=BranchBox.SelectedIndex-1 };
            if (SizeBox.SelectedIndex>0) n=n with { Size=sizes[SizeBox.SelectedIndex-1] };
            return n;
        });
        pending=false;
        Change(edited);
        return true;
    }
    void Edit(object sender,RoutedEventArgs e) => Commit();

    void Change(Tree next,HashSet<int>? selected=null)
    {
        doc.Apply(next,Selection,selected);
        if (selected!=null) Canvas.Selected=selected;
        RefreshTree();
    }

    void Link(object sender,RoutedEventArgs e)
    {
        if (!Commit() || Selection.Count!=2) return;
        var edge=Edge.Between(Selection.First(),Selection.Last());
        var links=Data.Links.ToList();
        if (!links.Remove(edge)) links.Add(edge);
        Change(new Tree(Data.Nodes,links.OrderBy(l=>l.From).ThenBy(l=>l.To).ToArray()));
    }

    void Add(object sender,RoutedEventArgs e)
    {
        if (!Commit() || Selection.Count!=1 || Data.Nodes.Length>=Tree.Limit) return;
        var n=Data.Index[Selection.First()];
        for (int ring=1;ring<=10;ring++)
        for (int i=0;i<8;i++)
        {
            int x=n.X+(int)Math.Round(100*ring*Math.Cos(i*Math.PI/4));
            int y=n.Y+(int)Math.Round(100*ring*Math.Sin(i*Math.PI/4));
            if (x is < -2320 or > 2320 || y is < -2320 or > 2320 ||
                Data.Nodes.Any(m=>Math.Abs(m.X-x)<76 && Math.Abs(m.Y-y)<76)) continue;
            var added=new Node(doc.MaxId+1,x,y,60,Math.Max(0,n.Branch),n.Item,"新天赋","待编辑");
            Change(new Tree([..Data.Nodes,added],[..Data.Links,new Edge(n.Id,added.Id)]),[added.Id]);
            Canvas.Frame([n.Id,added.Id]);
            NameBox.Focus();
            NameBox.SelectAll();
            return;
        }
        Status.Text="附近没有空位";
    }

    void Delete(object sender,RoutedEventArgs e)
    {
        if (!Commit() || Selection.Count==0 || Selection.Contains(Tree.Root)) return;
        if (MessageBox.Show(this,$"删除选中的 {Selection.Count} 个节点及连线？保存后可能影响已有玩家的加点。",
            "删除节点",MessageBoxButton.YesNo,MessageBoxImage.Warning,MessageBoxResult.No)!=MessageBoxResult.Yes) return;
        Change(new Tree(Data.Nodes.Where(n=>!Selection.Contains(n.Id)).ToArray(),
            Data.Links.Where(l=>!Selection.Contains(l.From) && !Selection.Contains(l.To)).ToArray()),[]);
    }

    void Undo(object sender,RoutedEventArgs e)
    {
        if (pending) { UpdateSelection(true); return; }
        if (!doc.CanUndo) return;
        Canvas.Selected=doc.Step(true);
        RefreshTree();
    }
    void Redo(object sender,RoutedEventArgs e)
    {
        if (pending || !doc.CanRedo) return;
        Canvas.Selected=doc.Step(false);
        RefreshTree();
    }
    bool SaveChanges()
    {
        if (!Commit()) return false;
        if (!doc.Dirty) return true;
        try
        {
            string backup=doc.Save();
            UpdateState();
            Status.Text="已保存  ·  已备份至 backups/talent-tree";
            Status.ToolTip=backup;
            return true;
        }
        catch (Exception ex)
        {
            MessageBox.Show(this,ex.Message,"未能保存",MessageBoxButton.OK,MessageBoxImage.Warning);
            return false;
        }
    }
    void Save(object sender,RoutedEventArgs e) => SaveChanges();
    void CheckClose(object? sender,CancelEventArgs e)
    {
        if (!doc.Dirty && !pending) return;
        var choice=MessageBox.Show(this,"保存对天赋树的修改吗？","天赋树编辑器",MessageBoxButton.YesNoCancel,MessageBoxImage.Question);
        e.Cancel=choice==MessageBoxResult.Cancel || choice==MessageBoxResult.Yes && !SaveChanges();
    }
    void Shortcuts(object sender,KeyEventArgs e)
    {
        if (Canvas.IsMouseCaptured)
        {
            if (e.Key==Key.Escape) Canvas.ReleaseMouseCapture();
            e.Handled=true;
            return;
        }
        if (Keyboard.Modifiers!=ModifierKeys.Control) return;
        if (e.Key==Key.S) SaveChanges();
        else if (e.Key==Key.F) { Query.Focus(); Query.SelectAll(); }
        else if (Keyboard.FocusedElement is TextBox box && (pending || box==Query || box==IconQuery)) return;
        else if (e.Key==Key.Z) Undo(sender,e);
        else if (e.Key==Key.Y) Redo(sender,e);
        else if (Keyboard.FocusedElement is not TextBox && e.Key==Key.A) SelectResults(sender,e);
        else return;
        e.Handled=true;
    }
    void Fit(object sender,RoutedEventArgs e) => Canvas.Frame(Data.Index.Keys);
    void Center(object sender,RoutedEventArgs e) => Canvas.Home();
    void Frame(object sender,RoutedEventArgs e) => Canvas.Frame(Selection);
    void ZoomIn(object sender,RoutedEventArgs e) => Canvas.Zoom(1.25);
    void ZoomOut(object sender,RoutedEventArgs e) => Canvas.Zoom(.8);
}
