# MQTT bridge

**Why:** field gateways that speak MQTT, not HTTP. The bridge only translates MQTT messages into
`POST /api/v1/ingest` (calculation layer design).

**Approaches:** (a) standalone program in the backend module, like the simulator: server login untouched, send code
reused (picked); (b) subscriber inside the server: skips the device key check and ties the server to the broker;
(c) separate build: no merge clash but copies the send code.

**Design**
- Topic `bumi/<device serial>/readings`, payload = ingest request body. `deviceSerial` may be left out.
- Device keys live in a `serial=key` file on the bridge host and never travel over MQTT.
- QoS 1, persistent session. A message is acknowledged only after the server took it (or it can never be taken).
- Server down / 5xx / 408 / 429: retry with growing wait, max 60 s. Other 4xx, bad JSON, unknown device: log and drop.
- Library: Eclipse Paho MQTT v3. The broker is not part of this work.

**Not included:** GPS positions (endpoint not merged yet), TLS certificates setup, installing a broker.
