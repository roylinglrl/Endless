package dev.endless.player;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Shared topology and ordered unlocks. Only the server writes player data. */
public final class TalentTree {
    public static final int ROOT = 9;
    public record Node(int id, int x, int y, int size, int branch, String item, String name, String effect) {}
    public record Link(Node a, Node b) {}
    public static final Map<Integer, Node> NODES;
    public static final List<Link> LINKS;
    private static final Map<Integer, List<Integer>> neighbors = new LinkedHashMap<>();

    static {
        var nodes = new LinkedHashMap<Integer, Node>();
        var links = new ArrayList<Link>();
        var graph = Objects.requireNonNull(TalentTree.class.getResourceAsStream("/assets/endless/talent/expedition.tsv"));
        List<int[]> pairs = new ArrayList<>();
        try (var reader = new BufferedReader(new InputStreamReader(graph, StandardCharsets.UTF_8))) {
            reader.readLine();
            for (String line; (line = reader.readLine()) != null;) {
                var col = line.split("\\t", -1);
                int id = Integer.parseInt(col[0]);
                var node = new Node(id, Integer.parseInt(col[1]), Integer.parseInt(col[2]),
                        Integer.parseInt(col[3]), Integer.parseInt(col[4]), col[5], col[6], col[7]);
                if (nodes.put(id, node) != null) throw new IllegalArgumentException("Duplicate talent " + id);
                neighbors.put(id, new ArrayList<>());
                if (!col[8].isBlank()) for (var to : col[8].split(",")) pairs.add(new int[]{id, Integer.parseInt(to)});
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (var pair : pairs) {
            int a = pair[0], b = pair[1];
            if (a >= b || !nodes.containsKey(b) || neighbors.get(a).contains(b))
                throw new IllegalArgumentException("Invalid talent link " + a + "/" + b);
            neighbors.get(a).add(b);
            neighbors.get(b).add(a);
            links.add(new Link(nodes.get(a), nodes.get(b)));
        }
        NODES = Collections.unmodifiableMap(nodes);
        LINKS = List.copyOf(links);
    }

    // Earlier adjacent nodes are prerequisites. Even around a loop the newest node is always refundable.
    private final LinkedHashMap<Integer, Integer> order = new LinkedHashMap<>();

    public TalentTree(List<Integer> saved) {
        order.put(ROOT, 0);
        for (int id : saved) learn(id);
    }

    public List<Integer> learned() {
        return order.keySet().stream().skip(1).toList();
    }

    public boolean lit(int id) { return order.containsKey(id); }

    public boolean available(int id) {
        if (lit(id) || !neighbors.containsKey(id)) return false;
        for (int other : neighbors.get(id)) if (lit(other)) return true;
        return false;
    }

    public boolean refundable(int id) {
        if (id == ROOT || !lit(id)) return false;
        for (int other : neighbors.get(id))
            if (order.getOrDefault(other, -1) > order.get(id)) return false;
        return true;
    }

    public boolean learn(int id) {
        if (!available(id)) return false;
        order.put(id, order.lastEntry().getValue() + 1);
        return true;
    }

    public boolean refund(int id) {
        if (!refundable(id)) return false;
        order.remove(id);
        return true;
    }
}
