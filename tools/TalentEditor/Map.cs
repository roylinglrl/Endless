using System.Windows;
using System.Windows.Input;
using System.Windows.Media;

namespace TalentEditor;

public class Map : FrameworkElement
{
    internal Tree Data = null!;
    internal Icons Icons = null!;
    internal HashSet<int> Selected = [], Matches = [];
    internal Action<HashSet<int>> Select = null!;
    internal Action<Tree> MoveNodes = null!;
    internal Action<string> ScaleChanged = null!;
    enum Mode { None, Pan, Move, Box }
    Mode mode;
    Point start, current, center, savedCenter;
    Vector delta;
    bool moved;
    int? hover;
    double scale = .68;
    static SolidColorBrush ColorOf(string hex)
    {
        var b = new SolidColorBrush((Color)ColorConverter.ConvertFromString(hex));
        b.Freeze();
        return b;
    }
    static Pen Stroke(string hex,double w)
    {
        Pen p = new(ColorOf(hex),w);
        p.Freeze();
        return p;
    }
    static readonly Brush back = ColorOf("#131E2A"), face = ColorOf("#25384A"), active = ColorOf("#13585C"),
        overlay = ColorOf("#333AEDD9");
    static readonly Pen grid = Stroke("#1C2A39",1), axis = Stroke("#233648",1), line = Stroke("#667888",1.4),
        gold = Stroke("#FFD075",2), selected = Stroke("#53F9DD",2.5), white = Stroke("#FFFFFF",1.6),
        rim = Stroke("#09121E",3);
    static readonly Pen[] branches = new[]{"#F8DB91","#8BC7F5","#EAA785","#C3A2F4","#9AC6A3","#F1C766"}
        .Select(h=>Stroke(h,1.6)).ToArray();

    public Map()
    {
        Focusable = true;
        ClipToBounds = true;
        RenderOptions.SetBitmapScalingMode(this,BitmapScalingMode.NearestNeighbor);
    }

    Point World(Point screen) => center + (screen - new Point(ActualWidth/2,ActualHeight/2))/scale;
    Point Screen(Node n)
    {
        var p = new Point(n.X,n.Y);
        if (mode == Mode.Move && Selected.Contains(n.Id)) p += delta;
        return new Point(ActualWidth/2,ActualHeight/2) + (p-center)*scale;
    }
    double Radius(Node n) => Math.Max(2, (n.Size==110 ? 42 : n.Size==60 ? 24 : 20)*scale);
    int? Hit(Point p)
    {
        int? id = null;
        double min = double.MaxValue;
        foreach (var n in Data.Nodes)
        {
            if (!Matches.Contains(n.Id) && !Selected.Contains(n.Id)) continue;
            var v = Screen(n)-p;
            if (Math.Max(Math.Abs(v.X),Math.Abs(v.Y)) > Math.Max(4,Radius(n)) || v.LengthSquared >= min) continue;
            min = v.LengthSquared;
            id = n.Id;
        }
        return id;
    }

    protected override void OnRender(DrawingContext dc)
    {
        dc.DrawRectangle(back,null,new Rect(RenderSize));
        if (Data == null) return;
        double step = 100 * scale;
        while (step < 30) step *= 5;
        double ox = ActualWidth/2-center.X*scale, oy = ActualHeight/2-center.Y*scale;
        for (double x=ox%step; x<ActualWidth; x+=step) dc.DrawLine(grid,new(x,0),new(x,ActualHeight));
        for (double y=oy%step; y<ActualHeight; y+=step) dc.DrawLine(grid,new(0,y),new(ActualWidth,y));
        dc.DrawLine(axis,new(ox,0),new(ox,ActualHeight));
        dc.DrawLine(axis,new(0,oy),new(ActualWidth,oy));
        foreach (var (a,b) in Data.Links)
        {
            var p = Screen(Data.Index[a]);
            var q = Screen(Data.Index[b]);
            if (Math.Max(p.X,q.X)<0 || Math.Min(p.X,q.X)>ActualWidth || Math.Max(p.Y,q.Y)<0 || Math.Min(p.Y,q.Y)>ActualHeight) continue;
            dc.DrawLine(Selected.Contains(a) || Selected.Contains(b) ? gold : line,p,q);
        }
        foreach (var n in Data.Nodes)
        {
            var p = Screen(n);
            var r = Math.Round(Radius(n));
            if (p.X < -r || p.Y < -r || p.X > ActualWidth+r || p.Y > ActualHeight+r) continue;
            bool on = Selected.Contains(n.Id);
            bool dim = !on && !Matches.Contains(n.Id) && hover != n.Id;
            if (dim) dc.PushOpacity(.26);
            Rect rect = new(Math.Round(p.X)-r,Math.Round(p.Y)-r,2*r,2*r);
            dc.DrawRectangle(null,rim,rect);
            dc.DrawRectangle(on ? active : face,on ? selected : branches[n.Branch+1],rect);
            if (r >= 5 && Icons[n.Item].Picture is {} icon)
            {
                var inset = Math.Max(1,Math.Round(r*.23));
                dc.DrawImage(icon,Rect.Inflate(rect,-inset,-inset));
            }
            if (on || hover == n.Id)
                dc.DrawRectangle(null,hover==n.Id ? white : selected,Rect.Inflate(rect,3,3));
            if (dim) dc.Pop();
        }
        if (mode == Mode.Box) dc.DrawRectangle(overlay,selected,new Rect(start,current));
    }

    public void Frame(IEnumerable<int> ids)
    {
        var nodes = ids.Select(id=>Data.Index[id]).ToArray();
        if (nodes.Length==0) return;
        int x1=nodes.Min(n=>n.X), x2=nodes.Max(n=>n.X), y1=nodes.Min(n=>n.Y), y2=nodes.Max(n=>n.Y);
        center = new Point((x1+x2)/2d,(y1+y2)/2d);
        scale = Math.Clamp(Math.Min(ActualWidth/(x2-x1+165),ActualHeight/(y2-y1+165)),.04,1.0);
        Changed();
    }
    public void Home()
    {
        center = new Point();
        scale = .68;
        Changed();
    }
    void Changed()
    {
        ScaleChanged($"{scale*100:0}%");
        InvalidateVisual();
    }
    public void Zoom(double factor,Point? focus=null)
    {
        if (mode != Mode.None) return;
        Point pivot = focus ?? new Point(ActualWidth/2,ActualHeight/2);
        var before = World(pivot);
        scale = Math.Clamp(scale*factor,.04,2.8);
        center += before-World(pivot);
        Changed();
    }
    protected override void OnMouseWheel(MouseWheelEventArgs e)
    {
        Zoom(Math.Pow(1.18,e.Delta/120d),e.GetPosition(this));
        e.Handled=true;
    }

    protected override void OnMouseDown(MouseButtonEventArgs e)
    {
        if (mode!=Mode.None) return;
        Focus();
        start = current = e.GetPosition(this);
        savedCenter = center;
        moved=false;
        delta=default;
        ToolTip=null;
        if (e.ChangedButton != MouseButton.Left || Keyboard.IsKeyDown(Key.Space)) mode=Mode.Pan;
        else if (Hit(start) is int id)
        {
            if ((Keyboard.Modifiers & (ModifierKeys.Control|ModifierKeys.Shift)) != 0)
            {
                var set = Selected.ToHashSet();
                if (!set.Add(id)) set.Remove(id);
                Select(set);
                return;
            }
            if (!Selected.Contains(id)) Select([id]);
            mode=Mode.Move;
        }
        else mode=Mode.Box;
        CaptureMouse();
    }

    protected override void OnMouseMove(MouseEventArgs e)
    {
        current=e.GetPosition(this);
        if (mode==Mode.None)
        {
            var id=Hit(current);
            Cursor = id.HasValue ? Cursors.Hand : Cursors.Cross;
            if (hover == id) return;
            hover=id;
            if (id is int i)
            {
                var n=Data.Index[i];
                ToolTip=$"#{n.Id}  {n.Name}\n{n.Effect}\n{n.Item}";
            }
            else ToolTip=null;
        }
        else
        {
            if (!moved && (current-start).Length < 4) return;
            moved=true;
            var shift = (current-start)/scale;
            if (mode==Mode.Pan) { center = savedCenter-shift; Cursor=Cursors.ScrollAll; }
            if (mode==Mode.Move)
            {
                Cursor=Cursors.SizeAll;
                var nodes=Selected.Select(id=>Data.Index[id]).ToArray();
                delta=new Vector(Math.Clamp(Math.Round(shift.X),-2320-nodes.Min(n=>n.X),2320-nodes.Max(n=>n.X)),
                    Math.Clamp(Math.Round(shift.Y),-2320-nodes.Min(n=>n.Y),2320-nodes.Max(n=>n.Y)));
            }
        }
        InvalidateVisual();
    }

    protected override void OnMouseUp(MouseButtonEventArgs e)
    {
        if (mode==Mode.None) return;
        if (mode==Mode.Box)
        {
            var rect=new Rect(start,current);
            var ids=(Keyboard.Modifiers & (ModifierKeys.Control|ModifierKeys.Shift))!=0 ? Selected.ToHashSet() : [];
            if (moved)
                foreach (var n in Data.Nodes)
                    if (Matches.Contains(n.Id) && rect.Contains(Screen(n))) ids.Add(n.Id);
            Select(ids);
        }
        else if (mode==Mode.Move)
        {
            if (moved) MoveNodes(Data.Change(Selected,n=>n with { X=n.X+(int)delta.X,Y=n.Y+(int)delta.Y }));
            else if (Hit(start) is int id) Select([id]);
        }
        ReleaseMouseCapture();
    }
    protected override void OnLostMouseCapture(MouseEventArgs e)
    {
        mode=Mode.None;
        hover=null;
        Cursor=Cursors.Arrow;
        InvalidateVisual();
    }
}
