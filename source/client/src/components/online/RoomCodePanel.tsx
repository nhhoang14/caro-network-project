export default function RoomCodePanel({ roomId }: { roomId: string }) {
  return (
    <>
      <div className="invite-label">MÃ PHÒNG CỦA BẠN</div>
      <div className="invite-code">
        <strong>{roomId}</strong>
      </div>
      <p className="room-code-help">Gửi mã này cho đối thủ để họ nhập và vào phòng.</p>
    </>
  );
}
