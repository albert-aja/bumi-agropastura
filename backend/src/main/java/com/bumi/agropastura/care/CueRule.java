package com.bumi.agropastura.care;

import java.util.List;

/**
 * One rule family. A rule that serves two modules is split into two classes, so each is checked against
 * its own module switch and scope.
 */
public interface CueRule {

    /** Organization module key, for example {@code livestock} or {@code crop_plantation}. */
    String module();

    /** Farm scope token, for example {@code livestock} or {@code crop}. */
    String scope();

    List<CareCueDto> cues(CueContext ctx);
}
