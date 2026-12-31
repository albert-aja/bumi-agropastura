package com.bumi.agropastura.care;

import java.util.List;

/**
 * One rule family. A rule that serves two modules is split into two classes, so each is checked against
 * its own module switch and scope.
 */
public interface CueRule {

    /** Organization module key, for example {@code livestock} or {@code crop_plantation}. */
    String module();

    /** Every module that turns this rule on; any one of them being enabled is enough. */
    default List<String> modules() {
        return List.of(module());
    }

    /** Name sent to the client when this rule fails, so it knows which silence not to trust. */
    default String family() {
        return module();
    }

    /** Farm scope token, for example {@code livestock} or {@code crop}. */
    String scope();

    List<CareCueDto> cues(CueContext ctx);
}
