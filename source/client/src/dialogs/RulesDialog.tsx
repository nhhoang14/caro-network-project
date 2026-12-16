import { Icon } from "../components/common/Icon";

export default function RulesDialog({ boardSize, onClose }: { boardSize: number; onClose: () => void }) {
  return (
    <>
      <ol className="rules-list">
        <li>
          <strong>X đi trước, O đi sau.</strong>
          <p>
            Luân phiên đặt một quân vào ô trống trên bàn cờ {boardSize} × {boardSize}.
          </p>
        </li>
        <li>
          <strong>Nối 5 quân để chiến thắng.</strong>
          <p>
            Theo hàng ngang, dọc hoặc chéo. Bản demo tính thắng khi có từ 5 quân liên tiếp, kể cả bị chặn hai
            đầu.
          </p>
        </li>
        <li>
          <strong>Mỗi người có 5 phút, mỗi lượt 30 giây.</strong>
          <p>
            Mỗi người chơi có tổng cộng 5 phút cho cả ván và tối đa 30 giây cho mỗi lượt. Hết giờ hoặc đầu
            hàng sẽ thua ván. Mất kết nối được tạm dừng tối đa 30 giây để kết nối lại.
          </p>
        </li>
        <li>
          <strong>Chơi theo cách của bạn.</strong>
          <p>
            Đấu với máy để luyện tập và đi lại. Tạo phòng rồi mở link mời ở trình duyệt khác hoặc tab độc lập
            để đấu online. Hai người đồng ý để chơi lại và đổi bên.
          </p>
        </li>
      </ol>
      <button className="button primary full" onClick={onClose}>
        Mình sẵn sàng rồi
        <Icon name="arrow" size={18} />
      </button>
    </>
  );
}
