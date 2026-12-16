import { useEffect, useRef, useState, type FormEvent } from "react";
import type { Message, SendCommand } from "../../types";
import { Icon } from "../common/Icon";

type Props = { active: boolean; messages: Message[]; me: string; connected: boolean; send: SendCommand };

const timeFormat = new Intl.DateTimeFormat("vi-VN", { hour: "2-digit", minute: "2-digit" });

export default function ChatPanel({ active, messages, me, connected, send }: Props) {
  const [chat, setChat] = useState("");
  const log = useRef<HTMLDivElement>(null);
  const lastMessage = messages.at(-1)?.id;
  useEffect(() => {
    const container = log.current;
    container?.scrollTo({ top: container.scrollHeight, behavior: "smooth" });
  }, [active, lastMessage]);

  if (!active) return null;

  function submitChat(event: FormEvent) {
    event.preventDefault();
    if (chat.trim() && send({ type: "chat", text: chat.trim() })) setChat("");
  }
  return (
    <div className="right-tab-chat">
      <div
        ref={log}
        className="chat-messages"
        role="log"
        aria-label="Tin nhắn trong phòng"
        aria-live="polite"
      >
        {messages.length ? (
          messages.map((message) => (
            <div key={message.id} className={`message ${message.userId === me ? "mine" : ""}`}>
              <div className="message-meta">
                <strong>{message.userId === me ? "Bạn" : message.name}</strong>
                <time>{timeFormat.format(message.at)}</time>
              </div>
              <p>{message.text}</p>
            </div>
          ))
        ) : (
          <div className="empty-chat">
            <span>
              <Icon name="chat" size={28} />
              <span className="chat-spark">✧</span>
            </span>
            <strong>Một lời chào, thêm một người bạn.</strong>
            <p>Gửi lời chào để bắt đầu câu chuyện nhé.</p>
          </div>
        )}
      </div>
      <form className="chat-form" onSubmit={submitChat}>
        <input
          aria-label="Nội dung tin nhắn"
          value={chat}
          onChange={(e) => setChat(e.target.value)}
          maxLength={300}
          placeholder="Gửi một lời chào…"
          disabled={!connected}
        />
        <button aria-label="Gửi tin nhắn" type="submit" disabled={!connected || !chat.trim()}>
          <Icon name="send" size={17} />
        </button>
      </form>
    </div>
  );
}
