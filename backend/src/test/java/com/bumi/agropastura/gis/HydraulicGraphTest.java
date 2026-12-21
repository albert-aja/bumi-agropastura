package com.bumi.agropastura.gis;

import com.bumi.agropastura.gis.entity.HydraulicEdge;
import com.bumi.agropastura.gis.entity.HydraulicNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HydraulicGraphTest {

    private static HydraulicNode node(UUID id, String kind, String code, String linkedTable, UUID linkedId) {
        HydraulicNode n = new HydraulicNode();
        n.setId(id);
        n.setNodeKind(kind);
        n.setCode(code);
        n.setName(code);
        n.setLinkedTable(linkedTable);
        n.setLinkedId(linkedId);
        n.setStatus("active");
        return n;
    }

    private static HydraulicEdge edge(UUID id, UUID from, UUID to) {
        HydraulicEdge e = new HydraulicEdge();
        e.setId(id);
        e.setFromNodeId(from);
        e.setToNodeId(to);
        e.setStatus("active");
        return e;
    }

    @Test
    void trace_diamondDag_respectsDirectionAndNoDuplicates() {
        UUID ws = UUID.randomUUID(), p1 = UUID.randomUUID(), m1 = UUID.randomUUID(), m2 = UUID.randomUUID();
        UUID z1Id = UUID.randomUUID(), z2Id = UUID.randomUUID(), z3Id = UUID.randomUUID();
        UUID z1 = UUID.randomUUID(), z2 = UUID.randomUUID(), z3 = UUID.randomUUID();

        List<HydraulicNode> nodes = List.of(
                node(ws, "water_source", "WS-1", null, null),
                node(p1, "pump", "P-1", null, null),
                node(m1, "manifold", "M-1", null, null),
                node(m2, "manifold", "M-2", null, null),
                node(z1, "zone_intake", "Z1", "zones", z1Id),
                node(z2, "zone_intake", "Z2", "zones", z2Id),
                node(z3, "zone_intake", "Z3", "zones", z3Id) // isolated
        );
        List<HydraulicEdge> edges = List.of(
                edge(UUID.randomUUID(), ws, p1),
                edge(UUID.randomUUID(), p1, m1),
                edge(UUID.randomUUID(), p1, m2),
                edge(UUID.randomUUID(), m1, z1),
                edge(UUID.randomUUID(), m1, z2),
                edge(UUID.randomUUID(), m2, z2)
        );

        HydraulicGraph.TraceResult down = HydraulicGraph.trace(nodes, edges, m1, "downstream");
        assertTrue(down.upstreamNodeIds().isEmpty());
        assertEquals(2, down.downstreamNodeIds().size());
        assertTrue(down.reachedZoneIds().containsAll(List.of(z1Id, z2Id)));
        assertFalse(down.reachedZoneIds().contains(z3Id));

        HydraulicGraph.TraceResult up = HydraulicGraph.trace(nodes, edges, z2, "upstream");
        assertTrue(up.downstreamNodeIds().isEmpty());
        assertEquals(4, up.upstreamNodeIds().size()); // m1, m2, p1, ws (no duplicates)
        assertTrue(up.upstreamNodeIds().containsAll(List.of(m1, m2, p1, ws)));

        assertEquals(1, HydraulicGraph.connectedWaterSourceCountForZone(nodes, edges, z1Id));
        assertEquals(1, HydraulicGraph.connectedWaterSourceCountForZone(nodes, edges, z2Id));
        assertEquals(0, HydraulicGraph.connectedWaterSourceCountForZone(nodes, edges, z3Id));
    }

    @Test
    void trace_terminatesOnCyclicGraphs() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        List<HydraulicNode> nodes = List.of(
                node(a, "junction", "A", null, null),
                node(b, "junction", "B", null, null),
                node(c, "junction", "C", null, null)
        );
        List<HydraulicEdge> edges = List.of(
                edge(UUID.randomUUID(), a, b),
                edge(UUID.randomUUID(), b, c),
                edge(UUID.randomUUID(), c, a)
        );

        HydraulicGraph.TraceResult res = HydraulicGraph.trace(nodes, edges, a, "both");
        assertEquals(2, res.downstreamNodeIds().size());
        assertEquals(2, res.upstreamNodeIds().size());
    }

    @Test
    void trace_rejectsInvalidDirection() {
        UUID a = UUID.randomUUID();
        List<HydraulicNode> nodes = List.of(node(a, "junction", "A", null, null));
        assertThrows(IllegalArgumentException.class, () -> HydraulicGraph.trace(nodes, List.of(), a, "sideways"));
    }
}
