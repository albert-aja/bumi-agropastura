package com.bumi.agropastura.gis;

import com.bumi.agropastura.gis.entity.HydraulicEdge;
import com.bumi.agropastura.gis.entity.HydraulicNode;

import java.util.*;

/**
 * Pure cycle-safe graph traversal for explicit hydraulic topology.
 * Connectivity is strictly edge-based — never inferred from geometric proximity.
 */
public final class HydraulicGraph {

    private HydraulicGraph() {}

    public static TraceResult trace(
            List<HydraulicNode> nodes,
            List<HydraulicEdge> edges,
            UUID rootNodeId,
            String direction
    ) {
        String dir = direction == null || direction.isBlank() ? "both" : direction.toLowerCase(Locale.ROOT);
        if (!dir.equals("downstream") && !dir.equals("upstream") && !dir.equals("both")) {
            throw new IllegalArgumentException("direction must be downstream, upstream, or both");
        }

        Map<UUID, HydraulicNode> nodeMap = new HashMap<>();
        for (HydraulicNode n : nodes) nodeMap.put(n.getId(), n);
        if (!nodeMap.containsKey(rootNodeId)) {
            throw new IllegalArgumentException("hydraulic node not found: " + rootNodeId);
        }

        Map<UUID, List<HydraulicEdge>> outgoing = new HashMap<>();
        Map<UUID, List<HydraulicEdge>> incoming = new HashMap<>();
        for (HydraulicEdge e : edges) {
            if (!isActive(e.getStatus())) continue;
            outgoing.computeIfAbsent(e.getFromNodeId(), k -> new ArrayList<>()).add(e);
            incoming.computeIfAbsent(e.getToNodeId(), k -> new ArrayList<>()).add(e);
        }

        Set<UUID> upstream = new LinkedHashSet<>();
        Set<UUID> downstream = new LinkedHashSet<>();
        Set<UUID> traversedEdges = new LinkedHashSet<>();

        if (dir.equals("upstream") || dir.equals("both")) {
            bfs(rootNodeId, incoming, true, nodeMap, upstream, traversedEdges);
        }
        if (dir.equals("downstream") || dir.equals("both")) {
            bfs(rootNodeId, outgoing, false, nodeMap, downstream, traversedEdges);
        }

        Set<UUID> reachedZones = new LinkedHashSet<>();
        HydraulicNode root = nodeMap.get(rootNodeId);
        if (isZoneNode(root)) reachedZones.add(root.getLinkedId());
        for (UUID nid : downstream) {
            HydraulicNode n = nodeMap.get(nid);
            if (n != null && isZoneNode(n)) reachedZones.add(n.getLinkedId());
        }
        for (UUID nid : upstream) {
            HydraulicNode n = nodeMap.get(nid);
            if (n != null && isZoneNode(n)) reachedZones.add(n.getLinkedId());
        }

        return new TraceResult(
                dir,
                new ArrayList<>(upstream),
                new ArrayList<>(downstream),
                new ArrayList<>(traversedEdges),
                new ArrayList<>(reachedZones)
        );
    }

    /** Counts distinct active water_source nodes with a directed upstream path reaching any intake node for zoneId. */
    public static int connectedWaterSourceCountForZone(
            List<HydraulicNode> nodes,
            List<HydraulicEdge> edges,
            UUID zoneId
    ) {
        Map<UUID, HydraulicNode> nodeMap = new HashMap<>();
        List<UUID> zoneNodes = new ArrayList<>();
        for (HydraulicNode n : nodes) {
            nodeMap.put(n.getId(), n);
            if (isActive(n.getStatus()) && isZoneNode(n) && zoneId.equals(n.getLinkedId())) {
                zoneNodes.add(n.getId());
            }
        }
        if (zoneNodes.isEmpty()) return 0;

        Map<UUID, List<HydraulicEdge>> incoming = new HashMap<>();
        for (HydraulicEdge e : edges) {
            if (isActive(e.getStatus())) {
                incoming.computeIfAbsent(e.getToNodeId(), k -> new ArrayList<>()).add(e);
            }
        }

        Set<UUID> sources = new HashSet<>();
        Set<UUID> dummyEdges = new HashSet<>();
        for (UUID zn : zoneNodes) {
            Set<UUID> upstream = new LinkedHashSet<>();
            bfs(zn, incoming, true, nodeMap, upstream, dummyEdges);
            for (UUID uid : upstream) {
                HydraulicNode n = nodeMap.get(uid);
                if (n != null && isActive(n.getStatus()) && "water_source".equals(n.getNodeKind())) {
                    sources.add(uid);
                }
            }
        }
        return sources.size();
    }

    private static void bfs(
            UUID start,
            Map<UUID, List<HydraulicEdge>> adj,
            boolean reverse,
            Map<UUID, HydraulicNode> nodeMap,
            Set<UUID> visitedNodes,
            Set<UUID> visitedEdges
    ) {
        Set<UUID> seen = new HashSet<>();
        seen.add(start);
        ArrayDeque<UUID> queue = new ArrayDeque<>();
        queue.add(start);

        while (!queue.isEmpty()) {
            UUID cur = queue.poll();
            for (HydraulicEdge e : adj.getOrDefault(cur, List.of())) {
                UUID next = reverse ? e.getFromNodeId() : e.getToNodeId();
                HydraulicNode nextNode = nodeMap.get(next);
                if (nextNode == null || !isActive(nextNode.getStatus())) continue;
                visitedEdges.add(e.getId());
                if (seen.add(next)) {
                    visitedNodes.add(next);
                    queue.add(next);
                }
            }
        }
    }

    private static boolean isActive(String status) {
        return status == null || "active".equals(status);
    }

    private static boolean isZoneNode(HydraulicNode n) {
        return n != null && "zones".equals(n.getLinkedTable()) && n.getLinkedId() != null;
    }

    public record TraceResult(
            String direction,
            List<UUID> upstreamNodeIds,
            List<UUID> downstreamNodeIds,
            List<UUID> traversedEdgeIds,
            List<UUID> reachedZoneIds
    ) {}
}
