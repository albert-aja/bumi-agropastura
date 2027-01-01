package com.bumi.agropastura.lineage;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class LineageDtos {

    private LineageDtos() {}

    /** A parent or a child. {@code profileVersionId} is its own pinned profile; null where it has none. */
    public record LineageNodeDto(String type, UUID id, String code, UUID profileVersionId, LocalDate startedOn,
                                 List<String> traceLotCodes, String note) {}

    /** The direct parents and children of one cohort. Empty lists mean nothing is linked. */
    public record CohortLineageDto(String type, UUID id, String code, UUID profileVersionId,
                                   List<LineageNodeDto> parents, List<LineageNodeDto> children) {}

    public record LineageLinkRequest(@NotNull CohortType childType, @NotNull UUID childId,
                                     @NotNull CohortType parentType, @NotNull UUID parentId,
                                     @Size(max = 500) String note) {}

    public record LineageLinkDto(UUID id, String childType, UUID childId, String parentType, UUID parentId,
                                 String action) {}
}
