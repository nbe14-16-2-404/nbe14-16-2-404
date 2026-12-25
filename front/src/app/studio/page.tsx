"use client";

import Link from "next/link";

import { useEffect, useState } from "react";

import { playUrl } from "@/domain/play/api";
import {
  type GameAppDto,
  type GameTemplateDto,
  type MyGameAppPage,
  createGame,
  deleteGame,
  duplicateGame,
  editorUrl,
  getGameTemplates,
  getMyGames,
  republishGame,
  unpublishGame,
} from "@/domain/studio/api";
import Pagination from "@/domain/vocabulary/components/Pagination";
import withLogin from "@/global/auth/hoc/withLogin";

const PAGE_SIZE = 10;

const statusLabel = (game: GameAppDto) => {
  if (game.status === "HIDDEN") return "운영자가 비공개로 바꿈";
  if (game.publishedVersion === 0) return "아직 발행 안 됨";
  return `${game.status === "PUBLISHED" ? "공개" : "공개 내림"} v${game.publishedVersion}`;
};

// 내가 만든 게임 목록 + 새 게임 만들기. 누르면 에디터(public/studio/editor.html)가 열린다.
export default withLogin(function Page() {
  const [page, setPage] = useState(1);
  const [games, setGames] = useState<MyGameAppPage | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  const [isCreating, setIsCreating] = useState(false);
  // 삭제·복제하거나 공개를 바꾸는 중인 게임이 있으면 그 버튼을 모두 잠근다.
  const [isChanging, setIsChanging] = useState(false);
  const [reloadCount, setReloadCount] = useState(0);
  const [templates, setTemplates] = useState<GameTemplateDto[]>([]);
  // "blank:3d", "blank:2d" 또는 "template:이름"
  const [start, setStart] = useState("blank:3d");

  const template = templates.find((t) => `template:${t.name}` === start);

  // 템플릿을 못 불러와도 빈 맵으로는 만들 수 있으므로 오류를 띄우지 않는다.
  useEffect(() => {
    let ignore = false;

    getGameTemplates().then((res) => {
      if (!ignore && res.ok) setTemplates(res.data);
    });

    return () => {
      ignore = true;
    };
  }, []);

  useEffect(() => {
    let ignore = false;

    getMyGames(page, PAGE_SIZE).then((res) => {
      if (ignore) return;

      // 마지막 쪽의 게임을 모두 지우면 그 쪽이 없어진다. 남은 마지막 쪽으로 옮긴다.
      if (res.ok && page > 1 && res.data.content.length === 0) {
        setPage(Math.max(1, res.data.pageable.totalPages));
        return;
      }

      setGames(res.ok ? res.data : null);
      setErrorMsg(res.ok ? "" : res.msg);
    });

    return () => {
      ignore = true;
    };
  }, [page, reloadCount]);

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
    const res = await createGame(
      title,
      template
        ? { template: template.name }
        : { dimension: start === "blank:2d" ? "2d" : "3d" },
    );
    if (!res.ok) {
      alert(res.msg);
      setIsCreating(false);
      return;
    }

    window.location.assign(editorUrl(res.data.id));
  };

  const handleDelete = async (game: GameAppDto) => {
    if (isChanging) return;
    if (
      !confirm(
        `'${game.title}' 게임을 삭제할까요?\n맵, 스크립트, 비밀키, 저장값이 모두 지워지고 되돌릴 수 없어요.`,
      )
    )
      return;

    setIsChanging(true);
    const res = await deleteGame(game.id);
    setIsChanging(false);
    if (!res.ok) alert(res.msg);

    // 실패했어도 다른 탭에서 발행했거나 지웠을 수 있으므로 목록을 다시 읽는다.
    setReloadCount((count) => count + 1);
  };

  const handleTogglePublic = async (game: GameAppDto) => {
    if (isChanging) return;
    const isPublic = game.status === "PUBLISHED";
    if (
      !confirm(
        isPublic
          ? `'${game.title}' 게임의 공개를 내릴까요?\n목록에서 빠지고 상품도 팔지 않아요. 지금 플레이 중인 사람은 바로 나가게 돼요.\n언제든 다시 공개할 수 있어요.`
          : `'${game.title}' 게임을 다시 공개할까요?\n마지막으로 발행한 v${game.publishedVersion}이 그대로 공개돼요.`,
      )
    )
      return;

    setIsChanging(true);
    const res = await (isPublic
      ? unpublishGame(game.id)
      : republishGame(game.id));
    setIsChanging(false);
    if (!res.ok) alert(res.msg);

    // 실패했어도 그사이 운영자가 비공개로 바꿨을 수 있으므로 목록을 다시 읽는다.
    setReloadCount((count) => count + 1);
  };

  const handleDuplicate = async (game: GameAppDto) => {
    if (isChanging) return;
    if (
      !confirm(
        `'${game.title}' 게임을 복제할까요?\n마지막으로 저장한 맵과 스크립트로 새 게임을 만들어요. 상품, 비밀키, 저장값은 복사하지 않아요.`,
      )
    )
      return;

    setIsChanging(true);
    const res = await duplicateGame(game.id);
    setIsChanging(false);
    if (!res.ok) alert(res.msg);

    // 새 게임은 첫 쪽 맨 위에 나온다. 응답만 못 받았을 수도 있으므로 실패해도 다시 읽는다.
    setPage(1);
    setReloadCount((count) => count + 1);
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
          aria-label="시작 맵"
          value={start}
          onChange={(e) => setStart(e.target.value)}
        >
          <option value="blank:3d">빈 3D 맵</option>
          <option value="blank:2d">빈 2D 맵</option>
          {templates.length > 0 && (
            <optgroup label="게임 템플릿">
              {templates.map((t) => (
                <option key={t.name} value={`template:${t.name}`}>
                  {t.title}
                </option>
              ))}
            </optgroup>
          )}
        </select>
        <button
          className="rounded bg-gray-700 px-4 text-white hover:bg-gray-800 disabled:opacity-50"
          type="submit"
          disabled={isCreating}
        >
          만들기
        </button>
      </form>

      {template && (
        <p className="rounded bg-gray-100 p-3 text-sm">
          {template.description}
        </p>
      )}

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
            <li key={game.id} className="flex flex-col gap-2 p-3">
              <div>
                <p className="font-bold break-words">{game.title}</p>
                <p className="text-xs text-gray-500">
                  {game.dimension.toUpperCase()} · {statusLabel(game)}
                  {game.publishedVersion > 0 &&
                    ` · 플레이 ${game.plays}번 · ${game.players}명`}
                </p>
              </div>
              {/* 이름 옆에 두면 단추가 많은 게임은 이름이 몇 글자만 보인다 */}
              <div className="flex flex-wrap justify-end gap-2">
                {game.status === "PUBLISHED" && (
                  <Link
                    href={playUrl(game.id)}
                    className="rounded border border-gray-700 px-3 py-1 text-sm hover:bg-gray-100"
                  >
                    플레이
                  </Link>
                )}
                {game.status !== "HIDDEN" && (
                  <button
                    type="button"
                    className="rounded border border-gray-700 px-3 py-1 text-sm hover:bg-gray-100 disabled:opacity-50"
                    aria-label={`${game.title} 복제`}
                    disabled={isChanging}
                    onClick={() => handleDuplicate(game)}
                  >
                    복제
                  </button>
                )}
                {game.publishedVersion > 0 && game.status !== "HIDDEN" && (
                  <button
                    type="button"
                    className="rounded border border-gray-700 px-3 py-1 text-sm hover:bg-gray-100 disabled:opacity-50"
                    aria-label={`${game.title} ${game.status === "PUBLISHED" ? "공개 내리기" : "다시 공개"}`}
                    disabled={isChanging}
                    onClick={() => handleTogglePublic(game)}
                  >
                    {game.status === "PUBLISHED" ? "공개 내리기" : "다시 공개"}
                  </button>
                )}
                {game.publishedVersion === 0 && game.status === "DRAFT" && (
                  <button
                    type="button"
                    className="rounded border border-red-600 px-3 py-1 text-sm text-red-600 hover:bg-red-50 disabled:opacity-50"
                    aria-label={`${game.title} 삭제`}
                    disabled={isChanging}
                    onClick={() => handleDelete(game)}
                  >
                    삭제
                  </button>
                )}
                <a
                  href={editorUrl(game.id)}
                  className="rounded border border-gray-700 px-3 py-1 text-sm hover:bg-gray-100"
                >
                  편집
                </a>
              </div>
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
