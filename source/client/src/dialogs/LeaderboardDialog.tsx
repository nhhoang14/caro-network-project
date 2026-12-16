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
        Xếp hạng theo tổng điểm (thắng +1, hòa +0,5, thua −1; tối thiểu 0). Nếu bằng điểm, hệ thống dùng các tiêu chí
        phụ để phân hạng.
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
                <th>TB nước thắng</th>
                <th>TB nước thua</th>
              </tr>
            </thead>
            <tbody>
              {leaderboard.map((sc, index) => {
                const isMe = sc.id === profileId;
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
                      <span>{sc.score.toFixed(1)} đ</span>
                    </td>
                    <td>
                      <span className="wins">{sc.wins}T</span> · <span className="draws">{sc.draws}H</span> ·{" "}
                      <span className="losses">{losses}B</span> ({sc.played})
                    </td>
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
