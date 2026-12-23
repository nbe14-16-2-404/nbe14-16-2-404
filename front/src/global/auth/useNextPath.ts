import { useSearchParams } from "next/navigation";

import { NEXT_PARAM, toSafeNextPath } from "@/global/auth/nextPath";

// 지금 주소의 next (로그인한 뒤 돌아갈 곳). 없거나 받을 수 없는 값이면 null.
export const useNextPath = () =>
  toSafeNextPath(useSearchParams().get(NEXT_PARAM));
