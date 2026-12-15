using System.IO;
using System.Text;
using System.Globalization;

namespace TalentEditor;

record Node(int Id, int X, int Y, int Size, int Branch, string Item, string Name, string Effect);
readonly record struct Edge(int From, int To)
{
    public static Edge Between(int a, int b) => new(Math.Min(a,b), Math.Max(a,b));
}

// Snapshots share immutable nodes. A multi-node move or icon edit is one history entry.
record Tree(Node[] Nodes, Edge[] Links)
{
    public const int Root = 9;
    public const int Limit = 1025; // TreeView carries at most 1024 learned IDs besides ROOT
    public const string Header = "id\tx\ty\tsize\tbranch\titem\tname\teffect\tlinks";
    public Dictionary<int,Node> Index { get; } = Nodes.ToDictionary(n => n.Id);

    public static Tree Read(string data)
    {
        using var lines = new StringReader(data);
        if (lines.ReadLine() != Header) throw new InvalidDataException("天赋表列名不匹配");
        List<Node> nodes = [];
        List<Edge> links = [];
        while (lines.ReadLine() is string line)
        {
            var c = line.Split('\t');
            int num(string value) => int.TryParse(value, NumberStyles.AllowLeadingSign, CultureInfo.InvariantCulture, out int v)
                ? v : throw new InvalidDataException($"第 {nodes.Count+2} 行数字无效");
            if (c.Length != 9) throw new InvalidDataException($"第 {nodes.Count+2} 行应有九列");
            var id = num(c[0]);
            if (c[8].Length != 0)
                foreach (var target in c[8].Split(',')) links.Add(new(id, num(target)));
            nodes.Add(new(id,num(c[1]),num(c[2]),num(c[3]),num(c[4]),c[5],c[6],c[7]));
        }
        var tree = new Tree(nodes.ToArray(),links.ToArray());
        tree.Validate();
        return tree;
    }

    public void Validate()
    {
        if (!Index.ContainsKey(Root) || Nodes.Length > Limit)
            throw new InvalidDataException($"必须保留起点 #{Root}，总数最多 {Limit}。");
        Dictionary<int,List<int>> neighbors = [];
        foreach (var n in Nodes)
        {
            if (n.Id <= 0 || n.Id > 100000 || n.Size is not (30 or 60 or 110) ||
                n.Branch is < -1 or > 4 || (n.Id == Root) != (n.Branch == -1) ||
                n.X is < -2320 or > 2320 || n.Y is < -2320 or > 2320)
                throw new InvalidDataException($"#{n.Id} 的编号、坐标、分支或尺寸无效");
            if (new[]{n.Item,n.Name,n.Effect}.Any(t => string.IsNullOrWhiteSpace(t) || t.IndexOfAny(['\t','\n','\r']) >= 0))
                throw new InvalidDataException($"#{n.Id} 的图标、名称和效果不能为空，不能包含换行或制表符。");
            neighbors.Add(n.Id,[]);
        }
        foreach (var (a,b) in Links)
        {
            if (a >= b || !neighbors.ContainsKey(a) || !neighbors.ContainsKey(b) || neighbors[a].Contains(b))
                throw new InvalidDataException($"无效连线 #{a} — #{b}");
            neighbors[a].Add(b);
            neighbors[b].Add(a);
        }
        HashSet<int> reached = [Root];
        Queue<int> queue = new();
        queue.Enqueue(Root);
        while (queue.TryDequeue(out int id))
            foreach (int adj in neighbors[id]) if (reached.Add(adj)) queue.Enqueue(adj);
        if (reached.Count != Nodes.Length)
            throw new InvalidDataException($"有 {Nodes.Length-reached.Count} 个节点无法从起点抵达，包含 #{Index.Keys.First(i=>!reached.Contains(i))}。请补上连线。");
        var dup = Nodes.GroupBy(n=>(n.X,n.Y)).FirstOrDefault(g=>g.Count()>1);
        if (dup != null) throw new InvalidDataException($"节点 {string.Join("、",dup.Select(n=>"#"+n.Id))} 的坐标重合");
    }

    public string Export(string newline)
    {
        Validate();
        var sb = new StringBuilder(Header).Append(newline);
        var groups = Links.ToLookup(e => e.From, e => e.To);
        foreach (var n in Nodes)
            sb.AppendJoin('\t',n.Id,n.X,n.Y,n.Size,n.Branch,n.Item,n.Name,n.Effect,string.Join(',',groups[n.Id])).Append(newline);
        return sb.ToString();
    }

    public Tree Change(HashSet<int> ids, Func<Node,Node> update)
    {
        var result = Nodes.Select(n=>ids.Contains(n.Id) ? update(n) : n).ToArray();
        return Nodes.SequenceEqual(result) ? this : new Tree(result, Links);
    }
}

class Document
{
    public const string Relative = "src/main/resources/assets/endless/talent/expedition.tsv";
    readonly string path, backups;
    string original;
    Tree saved;
    public Tree Data { get; private set; }
    public int MaxId { get; private set; }
    record Edit(Tree Before, Tree After, int[] Selected, int[] Result);
    readonly List<Edit> history = [];
    int cursor;
    public bool Dirty => Data != saved;
    public bool CanUndo => cursor > 0;
    public bool CanRedo => cursor < history.Count;

    public Document(string project)
    {
        path = Path.Combine(project,Relative);
        backups = Path.Combine(project,"backups","talent-tree");
        original = File.ReadAllText(path, new UTF8Encoding(false,true));
        saved = Data = Tree.Read(original);
        MaxId = Data.Nodes.Max(n=>n.Id);
        // Never reassign deleted IDs when reopening a project with existing saves.
        if (Directory.Exists(backups))
            foreach (var file in Directory.EnumerateFiles(backups,"expedition-*-id*.tsv"))
                if (int.TryParse(Path.GetFileNameWithoutExtension(file).Split("-id").Last(), out int id))
                    MaxId = Math.Max(MaxId,id);
    }

    public void Apply(Tree data, HashSet<int> selected, HashSet<int>? result = null)
    {
        if (data == Data) return;
        history.RemoveRange(cursor,history.Count-cursor);
        history.Add(new(Data,data,selected.ToArray(),(result ?? selected).ToArray()));
        if (history.Count > 150) history.RemoveAt(0);
        cursor = history.Count;
        Data = data;
        MaxId = Math.Max(MaxId,data.Nodes.Max(n=>n.Id));
    }

    public HashSet<int> Step(bool undo)
    {
        var edit = undo ? history[--cursor] : history[cursor++];
        Data = undo ? edit.Before : edit.After;
        return (undo ? edit.Selected : edit.Result).ToHashSet();
    }

    public string Save()
    {
        var text = Data.Export(original.Contains("\r\n") ? "\r\n" : "\n");
        Directory.CreateDirectory(backups);
        var backup = Path.Combine(backups,$"expedition-{DateTime.Now:yyyyMMdd-HHmmss-fffffff}-id{MaxId}.tsv");
        var temp = path + "." + Guid.NewGuid() + ".tmp";
        try
        {
            File.WriteAllText(temp,text,new UTF8Encoding(false));
            if (File.ReadAllText(path) != original)
                throw new IOException("天赋表已被其他程序修改。请先核对磁盘上的版本，未覆盖原文件。");
            File.Replace(temp,path,backup);
        }
        finally { if (File.Exists(temp)) File.Delete(temp); }
        original = text;
        saved = Data;
        return backup;
    }
}
