package com.bumi.agropastura.platform.jobs;

import com.bumi.agropastura.mapper.CalcJobMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class JobQueue {

    private final CalcJobMapper jobs;

    /** @return false when a live (pending or running) job for the same module/subject/period already exists */
    public boolean enqueue(JobRequest r) {
        return jobs.enqueue(r) == 1;
    }
}
