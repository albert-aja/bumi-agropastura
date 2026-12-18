package com.bumi.agropastura.platform.jobs;

import com.bumi.agropastura.dto.ApiDtos.RunResultDto;
import com.bumi.agropastura.entity.CalcJob;
import org.springframework.stereotype.Service;

/** Plans follow-up jobs after a job is done. No-op until Task 6. */
@Service
public class CascadeService {
    public void afterRun(CalcJob job, RunResultDto result) {
        // Task 6
    }
}
