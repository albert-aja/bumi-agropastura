package com.bumi.agropastura.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bumi.agropastura.entity.CalcJob;
import com.bumi.agropastura.platform.jobs.JobRequest;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface CalcJobMapper extends BaseMapper<CalcJob> {

    /** Inserts a pending job; returns 0 when a pending job for the same key already exists. */
    @Insert("""
            insert into calc_jobs (farm_id, module_key, subject_type, subject_id, period_date, origin_date, reason)
            values (#{r.farmId}, #{r.moduleKey}, #{r.subjectType}, #{r.subjectId}, #{r.periodDate}, #{r.originDate}, #{r.reason})
            on conflict (module_key, subject_type, subject_id, period_date) where status = 'pending'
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

    /**
     * Returns jobs stuck in 'running' longer than the lease (worker died mid-pass) to the queue. A job becomes
     * 'failed' instead when it is out of attempts, when a pending job for the same key already exists, or when a
     * newer stale sibling is reclaimed in the same statement (either would violate the pending-only unique index).
     */
    @Update("""
            with stale as (
                select j.id,
                       case when j.attempts >= #{maxAttempts}
                              or exists (select 1 from calc_jobs p where p.status = 'pending'
                                         and p.module_key = j.module_key and p.subject_type = j.subject_type
                                         and p.subject_id = j.subject_id and p.period_date = j.period_date)
                              or exists (select 1 from calc_jobs n where n.status = 'running' and n.id > j.id
                                         and n.started_at < now() - make_interval(secs => #{leaseSeconds})
                                         and n.module_key = j.module_key and n.subject_type = j.subject_type
                                         and n.subject_id = j.subject_id and n.period_date = j.period_date)
                            then 'failed' else 'pending' end as next_status
                from calc_jobs j
                where j.status = 'running' and j.started_at < now() - make_interval(secs => #{leaseSeconds})
                for update of j skip locked)
            update calc_jobs c set status = s.next_status,
                   last_error = coalesce(c.last_error, 'stale running reclaimed'),
                   finished_at = case when s.next_status = 'failed' then now() else null end
            from stale s where c.id = s.id""")
    int reclaimStale(@Param("leaseSeconds") long leaseSeconds, @Param("maxAttempts") int maxAttempts);

    /** True when a pending job exists for the same key as {@code jobId} (other than itself). */
    @Select("""
            select exists (select 1 from calc_jobs p join calc_jobs j on j.id = #{jobId}
                           where p.id <> j.id and p.status = 'pending' and p.module_key = j.module_key
                             and p.subject_type = j.subject_type and p.subject_id = j.subject_id
                             and p.period_date = j.period_date)""")
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    boolean hasPendingSibling(@Param("jobId") long jobId);
}
