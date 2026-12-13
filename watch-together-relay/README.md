# Watch Together relay (optional)

Streamora v1.2.63 rooms run over a public MQTT-over-WebSocket broker
with AES-GCM-encrypted payloads and hashed topics, so no server is
required and no account/payment is needed. Public brokers have no
uptime guarantee.

For a private, reliable relay, deploy any MQTT broker with secure
WebSocket support (e.g. Mosquitto/EMQX) and point the client at it.
Example Mosquitto listener:

```
listener 8884
protocol websockets
allow_anonymous false
password_file /etc/mosquitto/passwd
cafile /etc/mosquitto/ca.crt
certfile /etc/mosquitto/server.crt
keyfile /etc/mosquitto/server.key
```

Payloads stay end-to-end encrypted with the room-code key either way;
the relay only sees hashed topics and ciphertext. Never send server
credentials or stream URLs through the room.
