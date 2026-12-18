package com.bumi.agropastura.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.platform.jobs.JobRequest;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface CalcJobMapper extends BaseMapper<CalcJob> {

    /** Inserts a pending job; returns 0 when a live (pending/running) job for the same key exists. */
    @Insert("""
            insert into calc_jobs (farm_id, module_key, subject_type, subject_id, period_date, origin_date, reason)
            values (#{r.farmId}, #{r.moduleKey}, #{r.subjectType}, #{r.subjectId}, #{r.periodDate}, #{r.originDate}, #{r.reason})
            on conflict (module_key, subject_type, subject_id, period_date) where status in ('pending','running')
            do nothing""")
    int enqueue(@Param("r") JobRequest r);

    /**
     * Atomically moves up to {@code max} pending jobs to running. SKIP LOCKED lets concurrent workers claim
     * disjoint sets. flushCache: this is a write, never serve it from MyBatis' session cache.
     */
    @Select("""
            update calc_jobs set status = 'running', started_at = now(), attempts = attempts + 1
            where id in (select id from calc_jobs where status = 'pending' order by period_date, id
                         for update skip locked limit #{max})
            returning *""")
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    List<CalcJob> claim(@Param("max") int max);
}
