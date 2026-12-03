export const MAX_PAYLOAD_BYTES = 1_000_000;

export function encodeFrame(payload) {
  const data = Buffer.from(JSON.stringify(payload), "utf8");
  if (data.length < 1 || data.length > MAX_PAYLOAD_BYTES)
    throw new Error("Độ dài payload TCP phải từ 1 đến 1.000.000 byte.");
  const frame = Buffer.allocUnsafe(4 + data.length);
  frame.writeInt32BE(data.length, 0);
  data.copy(frame, 4);
  return frame;
}

/** Incremental framing: retain at most one validated payload and a four-byte header. */
export class FrameDecoder {
  header = Buffer.alloc(4);
  headerBytes = 0;
  payload = null;
  payloadBytes = 0;

  constructor(onFrame) {
    this.onFrame = onFrame;
  }

  push(chunk) {
    let offset = 0;
    while (offset < chunk.length) {
      if (this.payload === null) {
        const size = Math.min(4 - this.headerBytes, chunk.length - offset);
        chunk.copy(this.header, this.headerBytes, offset, offset + size);
        this.headerBytes += size;
        offset += size;
        if (this.headerBytes < 4) continue;
        const length = this.header.readInt32BE(0);
        if (length < 1 || length > MAX_PAYLOAD_BYTES)
          throw new Error(`Độ dài frame TCP không hợp lệ: ${length}`);
        this.payload = Buffer.allocUnsafe(length);
        this.payloadBytes = 0;
      }
      const size = Math.min(this.payload.length - this.payloadBytes, chunk.length - offset);
      chunk.copy(this.payload, this.payloadBytes, offset, offset + size);
      this.payloadBytes += size;
      offset += size;
      if (this.payloadBytes === this.payload.length) {
        const body = this.payload;
        this.payload = null;
        this.headerBytes = 0;
        this.payloadBytes = 0;
        this.onFrame(body);
      }
    }
  }

  end() {
    if (this.headerBytes !== 0 || this.payload !== null)
      throw new Error("Kết nối đóng khi chưa nhận đủ frame TCP.");
  }
}
