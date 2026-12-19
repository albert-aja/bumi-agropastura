package com.bumi.agropastura.simulator;

import java.util.List;

/** Where the simulator sends readings: one device's batch per call, authenticated with that device's key. */
public interface IngestSink {
    /**
     * @return the ingest response
     * @throws IngestException when the endpoint answers with anything but 200 (after retries, if any)
     */
    IngestResultDto send(String serial, String key, List<SimReading> batch);
}
