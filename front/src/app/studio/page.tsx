"use client";

import { useEffect, useState } from "react";

import {
  type Dimension,
  type GameAppDto,
  type GameAppPage,
  createGame,
  editorUrl,
  getMyGames,
} from "@/domain/studio/api";
import Pagination from "@/domain/vocabulary/components/Pagination";
import withLogin from "@/global/auth/hoc/withLogin";

const PAGE_SIZE = 10;

const statusLabel = (game: GameAppDto) => {
  if (game.status === "HIDDEN") return "운영자가 비공개로 바꿈";
  return game.publishedVersion > 0
    ? `공개 v${game.publishedVersion}`
    : "아직 발행 안 됨";
};

// 내가 만든 게임 목록 + 새 게임 만들기. 누르면 에디터(public/studio/editor.html)가 열린다.
export default withLogin(function Page() {
  const [page, setPage] = useState(1);
  const [games, setGames] = useState<GameAppPage | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  const [isCreating, setIsCreating] = useState(false);

  useEffect(() => {
    let ignore = false;

    getMyGames(page, PAGE_SIZE).then((res) => {
      if (ignore) return;

      setGames(res.ok ? res.data : null);
      setErrorMsg(res.ok ? "" : res.msg);
    });

    return () => {
      ignore = true;
    };
  }, [page]);

  // 에디터에서 "뒤로 가기"로 오면 브라우저가 떠날 때 화면을 그대로 되살리기도 한다. 그때 잠긴 버튼을 푼다.
  useEffect(() => {
    const unlock = () => setIsCreating(false);
    window.addEventListener("pageshow", unlock);
    return () => window.removeEventListener("pageshow", unlock);
  }, []);

  const handleSubmit = async (e: React.SyntheticEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (isCreating) return;

    const formData = new FormData(e.currentTarget);
    const title = String(formData.get("title")).trim();
    if (!title) {
      alert("게임 이름을 입력해 주세요.");
      return;
    }

    setIsCreating(true);
    const res = await createGame(title, formData.get("dimension") as Dimension);
    if (!res.ok) {
      alert(res.msg);
      setIsCreating(false);
      return;
    }

    window.location.assign(editorUrl(res.data.id));
  };

  return (
    <div className="flex flex-col gap-4 p-4">
      <h1 className="text-xl font-bold">내가 만든 게임</h1>

      <form className="flex gap-2" onSubmit={handleSubmit}>
        <input
          className="min-w-0 flex-1 rounded border border-gray-300 p-2"
          name="title"
          placeholder="새 게임 이름"
          aria-label="새 게임 이름"
          maxLength={40}
        />
        <select
          className="rounded border border-gray-300 p-2"
          name="dimension"
          aria-label="2D 또는 3D"
          defaultValue="3d"
        >
          <option value="3d">3D</option>
          <option value="2d">2D</option>
        </select>
        <button
          className="rounded bg-gray-700 px-4 text-white hover:bg-gray-800 disabled:opacity-50"
          type="submit"
          disabled={isCreating}
        >
          만들기
        </button>
      </form>

      <p className="text-xs text-gray-500">
        에디터는 마우스와 키보드가 있는 넓은 화면에서 쓰기 좋아요.
      </p>

      {errorMsg && <p className="text-red-600">{errorMsg}</p>}

      {!games && !errorMsg && <p className="text-gray-500">불러오는 중</p>}

      {games && games.content.length === 0 && (
        <p className="py-10 text-center text-gray-500">
          아직 만든 게임이 없어요. 이름을 정하고 첫 게임을 만들어 보세요.
        </p>
      )}

      {games && games.content.length > 0 && (
        <ul className="divide-y rounded border">
          {games.content.map((game) => (
            <li key={game.id} className="flex items-center gap-3 p-3">
              <div className="min-w-0 flex-1">
                <p className="truncate font-bold">{game.title}</p>
                <p className="text-xs text-gray-500">
                  {game.dimension.toUpperCase()} · {statusLabel(game)}
                </p>
              </div>
              <a
                href={editorUrl(game.id)}
                className="rounded border border-gray-700 px-3 py-1 text-sm hover:bg-gray-100"
              >
                편집
              </a>
            </li>
          ))}
        </ul>
      )}

      {games && (
        <Pagination
          page={page}
          totalPages={games.pageable.totalPages}
          onChange={setPage}
        />
      )}
    </div>
  );
});
