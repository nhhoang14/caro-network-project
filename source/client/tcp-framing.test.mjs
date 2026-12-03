import test from "node:test";
import assert from "node:assert/strict";
import { FrameDecoder, encodeFrame, MAX_PAYLOAD_BYTES } from "./tcp-framing.mjs";

test("TCP decoder handles split headers, split UTF-8 and coalesced frames", () => {
  const received = [];
  const decoder = new FrameDecoder(body => received.push(JSON.parse(body.toString("utf8"))));
  const messages = [{ type: "chat", text: "Xin chào bạn" }, { type: "pong" }];
  const frames = messages.map(encodeFrame);
  assert.equal(frames[0].readInt32BE(0), Buffer.byteLength(JSON.stringify(messages[0])));
  const combined = Buffer.concat(frames);
  for (const byte of combined) decoder.push(Buffer.from([byte]));
  decoder.push(combined);
  decoder.end();
  assert.deepEqual(received, [...messages, ...messages]);
});

test("TCP decoder rejects zero, negative and oversized lengths before allocation", () => {
  for (const length of [-4, -1, 0, MAX_PAYLOAD_BYTES + 1, 2147483647]) {
    const decoder = new FrameDecoder(() => assert.fail("invalid frame accepted"));
    const header = Buffer.alloc(4);
    header.writeInt32BE(length);
    assert.throws(() => decoder.push(header), /không hợp lệ/);
    assert.equal(decoder.payload, null);
  }
});

test("TCP decoder reports EOF in header or payload, and accepts maximum valid payload", () => {
  for (const bytes of [Buffer.from([0, 0]), Buffer.from([0, 0, 0, 4, 123])]) {
    const decoder = new FrameDecoder(() => {});
    decoder.push(bytes);
    assert.throws(() => decoder.end(), /chưa nhận đủ/);
  }
  const decoder = new FrameDecoder(body => assert.equal(body.length, MAX_PAYLOAD_BYTES));
  const frame = Buffer.alloc(4 + MAX_PAYLOAD_BYTES, 32);
  frame.writeInt32BE(MAX_PAYLOAD_BYTES);
  decoder.push(frame);
  decoder.end();
  assert.throws(() => encodeFrame({ text: "x".repeat(MAX_PAYLOAD_BYTES) }), /Độ dài payload/);
});
