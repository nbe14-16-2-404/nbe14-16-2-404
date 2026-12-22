package com.demo.blox.game;

/**
 * 플랫폼에 등록된 게임(Experience) 하나.
 *
 * <p>로블록스처럼 "편집 중인 버전(draft)"과 "공개된 버전(published)"을 나눠 둔다.
 * 에디터에서 저장하면 draft 만 바뀌고, 발행(Publish)을 눌러야 플레이어가 보는 published 가 바뀐다.
 */
public class GameRecord {

    public long id;
    public String title;
    public String description = "";
    public Place draft = new Place();
    /** 아직 발행 전이면 null */
    public Place published;
    public int version;
    /**
     * 스크립트가 http.fetch 로 부를 수 있는 도메인 목록 (로블록스 게임 설정의 "Allow HTTP Requests" 에 해당).
     * 비어 있으면 외부 호출 불가. 비밀키 값은 여기가 아니라 SecretStore 에 따로 둔다 (게임 조회 API 로 새지 않게).
     */
    public java.util.List<String> allowedHosts = new java.util.ArrayList<>();
    public long createdAt;
    public long updatedAt;
    public long publishedAt;
}
