"use client";

import { useSyncExternalStore } from "react";

// 대전 화면을 2D(말풍선 목록)로 볼지, 3D 장면을 함께 볼지.
export type ViewMode = "2d" | "3d";

// 고른 화면을 이 브라우저에 기억해, 다음 대전에서도 같은 화면으로 연다.
const STORAGE_KEY = "game.viewMode";

// 처음에는 2D로 연다. 느린 기기에서도 바로 대전할 수 있게 하고, 3D는 사용자가 골랐을 때만 켠다.
const DEFAULT_MODE: ViewMode = "2d";

// 같은 탭 안에서 바꿨을 때 다른 구독자(같은 화면의 다른 컴포넌트)에게 알리기 위한 목록
const listeners = new Set<() => void>();

// 저장소를 쓸 수 없는 브라우저에서 이번 방문 동안만 기억하는 값
let memoryMode: ViewMode | null = null;

function read(): ViewMode {
  try {
    return localStorage.getItem(STORAGE_KEY) === "3d" ? "3d" : DEFAULT_MODE;
  } catch {
    // 시크릿 모드 등에서 저장소를 막아 두면 읽기에서 예외가 난다. 그때는 기본값으로 연다.
    return DEFAULT_MODE;
  }
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  // 다른 탭에서 바꾼 값도 따라간다.
  window.addEventListener("storage", listener);
  return () => {
    listeners.delete(listener);
    window.removeEventListener("storage", listener);
  };
}

export function setViewMode(mode: ViewMode) {
  try {
    localStorage.setItem(STORAGE_KEY, mode);
  } catch {
    // 저장하지 못해도 이번 화면에서는 바꾼 값으로 보여 줘야 하므로, 아래에서 메모리 값으로 알린다.
    memoryMode = mode;
  }
  listeners.forEach((listener) => listener());
}

function getSnapshot(): ViewMode {
  return memoryMode ?? read();
}

// 서버에서 그릴 때는 저장소를 모르므로 기본값(2D)으로 그린다.
function getServerSnapshot(): ViewMode {
  return DEFAULT_MODE;
}

/** 대전 화면의 2D/3D 선택. 값을 바꾸려면 setViewMode를 부른다. */
export default function useViewMode(): ViewMode {
  return useSyncExternalStore(subscribe, getSnapshot, getServerSnapshot);
}
