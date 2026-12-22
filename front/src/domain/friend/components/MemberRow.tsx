type Props = {
  nickname: string;
  profileImgUrl: string;
  // 닉네임 아래에 작게 보여 줄 글 (플레이 중인 게임, 요청한 날 등)
  description?: string;
  // 오른쪽에 둘 버튼들
  children?: React.ReactNode;
};

// 친구 화면의 목록 한 줄. 프로필 사진·닉네임 왼쪽, 버튼 오른쪽.
export default function MemberRow({
  nickname,
  profileImgUrl,
  description,
  children,
}: Props) {
  return (
    <li className="flex items-center gap-3 p-3">
      <img
        src={profileImgUrl}
        width="36"
        alt=""
        className="aspect-[1/1] shrink-0 rounded-full object-cover"
      />
      <div className="min-w-0 flex-grow">
        <div className="truncate font-bold">{nickname}</div>
        {description && (
          <div className="truncate text-sm text-gray-500">{description}</div>
        )}
      </div>
      <div className="flex shrink-0 gap-2">{children}</div>
    </li>
  );
}

type ButtonProps = {
  onClick: () => void;
  disabled?: boolean;
  // true면 채워진 버튼(수락·요청처럼 주로 누를 버튼)
  primary?: boolean;
  children: React.ReactNode;
};

export function RowButton({
  onClick,
  disabled,
  primary,
  children,
}: ButtonProps) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      className={`rounded border px-3 py-1 text-sm disabled:cursor-not-allowed disabled:opacity-40 ${
        primary
          ? "border-gray-700 bg-gray-700 text-white hover:bg-gray-800"
          : "hover:bg-gray-100"
      }`}
    >
      {children}
    </button>
  );
}
