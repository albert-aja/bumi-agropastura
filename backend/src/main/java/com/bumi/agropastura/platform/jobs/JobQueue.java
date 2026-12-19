package com.bumi.agropastura.platform.jobs;

import com.bumi.agropastura.mapper.CalcJobMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class JobQueue {

    private final CalcJobMapper jobs;

    /** @return false when a pending job for the same module/subject/period already exists (a running one does not block) */
    public boolean enqueue(JobRequest r) {
        return jobs.enqueue(r) == 1;
    }
}
