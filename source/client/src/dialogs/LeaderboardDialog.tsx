import { Icon } from "../components/common/Icon";
import type { Score } from "../types";

export default function LeaderboardDialog({
  leaderboard,
  profileId,
}: {
  leaderboard: Score[];
  profileId: string;
}) {
  return (
    <>
      <p className="modal-description rank-description">
        Xếp hạng theo 4 tiêu chí: <strong>1. Tổng điểm (Thắng: 1đ, Hòa: 0.5đ, Thua: 0đ)</strong> ↓ ·{" "}
        <strong>2. TB điểm đối thủ</strong> ↓ · <strong>3. TB nước đi thắng</strong> ↑ ·{" "}
        <strong>4. TB nước đi thua</strong> ↓.
      </p>
      {leaderboard.length ? (
        <div className="rank-table">
          <table>
            <thead>
              <tr>
                <th>#</th>
                <th>Kỳ thủ</th>
                <th>Tổng điểm</th>
                <th>Thành tích (T-H-B)</th>
                <th>TB điểm ĐT</th>
                <th>TB nước thắng</th>
                <th>TB nước thua</th>
              </tr>
            </thead>
            <tbody>
              {leaderboard.map((sc, index) => {
                const isMe = sc.id === profileId;
                const totalScore = typeof sc.score === "number" ? sc.score : sc.wins * 1.0 + sc.draws * 0.5;
                const losses = sc.losses ?? sc.played - sc.wins - sc.draws;

                return (
                  <tr key={sc.id} className={isMe ? "is-me" : ""}>
                    <td>{String(index + 1).padStart(2, "0")}</td>
                    <td>
                      <div>
                        <strong>{sc.name}</strong>
                        {isMe && <span>BẠN</span>}
                      </div>
                    </td>
                    <td>
                      <span>{totalScore.toFixed(1)} đ</span>
                    </td>
                    <td>
                      <span className="wins">{sc.wins}T</span> · <span className="draws">{sc.draws}H</span> ·{" "}
                      <span className="losses">{losses}B</span> ({sc.played})
                    </td>
                    <td>{Number(sc.avgOpponentScore ?? 0).toFixed(1)} đ</td>
                    <td>{sc.avgWinMoves ? sc.avgWinMoves.toFixed(1) : "—"}</td>
                    <td>{sc.avgLossMoves ? sc.avgLossMoves.toFixed(1) : "—"}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      ) : (
        <div className="modal-empty">
          <Icon name="trophy" size={36} />
          <h3>Chưa có kết quả online.</h3>
          <p>Hoàn thành một trận online để xuất hiện trên bảng xếp hạng.</p>
        </div>
      )}
    </>
  );
}
