package com.back.domain.play.game.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.dto.GameAppDto;
import com.back.domain.play.game.dto.GameDraftDto;
import com.back.domain.play.game.dto.GameVersionDto;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameAppStatus;
import com.back.domain.play.game.entity.GameVersion;
import com.back.domain.play.game.event.GameHiddenEvent;
import com.back.domain.play.game.place.Part;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.place.ScriptModule;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.play.game.repository.GameVersionRepository;
import com.back.domain.play.game.sample.GameSample;
import com.back.domain.play.game.sample.GameSampleService;
import com.back.domain.play.report.GameReportRepository;
import com.back.domain.play.script.ServerScript;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Set;

/** 게임 만들기 → 초안 저장 → 발행. 없는 게임은 모두 404-1, 주인이 아니면 403-3. */
@Service
@RequiredArgsConstructor
public class GameAppService {
    static final int MAX_ALLOWED_HOSTS = 10;
    static final int MAX_LISTED_VERSIONS = 50;

    private final GameAppRepository gameAppRepository;
    private final GameVersionRepository gameVersionRepository;
    private final GameSampleService gameSampleService;
    private final GameReportRepository gameReportRepository;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public Page<GameApp> findPublishedPage(int page, int pageSize) {
        return gameAppRepository.findByStatus(GameAppStatus.PUBLISHED, latestPublishedFirst(page, pageSize));
    }

    /** 이름에 검색어가 들어간 공개 게임. 앞뒤 공백은 무시하고, 검색어가 비었으면 전체를 준다. */
    @Transactional(readOnly = true)
    public Page<GameApp> searchPublishedPage(String kw, int page, int pageSize) {
        String title = kw.replace("\0", "").strip(); // PostgreSQL은 \0이 든 글자를 받으면 오류를 낸다
        if (title.isEmpty()) return findPublishedPage(page, pageSize);

        return gameAppRepository.findByStatusAndTitleContainingIgnoreCase(
                GameAppStatus.PUBLISHED, title, latestPublishedFirst(page, pageSize));
    }

    private static PageRequest latestPublishedFirst(int page, int pageSize) {
        return PageRequest.of(page - 1, pageSize, Sort.by(Sort.Direction.DESC, "publishedAt", "id"));
    }

    @Transactional(readOnly = true)
    public Page<GameApp> findMyPage(Member actor, int page, int pageSize) {
        return gameAppRepository.findByOwnerId(
                actor.getId(),
                PageRequest.of(page - 1, pageSize, Sort.by(Sort.Direction.DESC, "id"))
        );
    }

    /** 공개된 게임만 찾는다. 발행 전이거나 비공개면 있다는 사실도 알리지 않고 404-1로 답한다. */
    @Transactional(readOnly = true)
    public GameApp findPublished(long id) {
        return gameAppRepository.findByIdAndStatus(id, GameAppStatus.PUBLISHED).get();
    }

    @Transactional
    public GameApp create(Member owner, String title, String description, Place place) {
        return create(owner, title, description, List.of(), place);
    }

    @Transactional
    public GameApp create(Member owner, String title, String description, List<String> allowedHosts, Place place) {
        checkLimits(place);
        place.normalize();
        GameApp gameApp = gameAppRepository.save(new GameApp(owner, title.strip(), description.strip(), place.dimension));
        gameVersionRepository.save(new GameVersion(
                gameApp, GameVersion.DRAFT, gameApp.getTitle(), gameApp.getDescription(), cleanHosts(allowedHosts),
                place.dimension, place.skyColor, objectMapper.writeValueAsString(place.parts), place.script,
                objectMapper.writeValueAsString(place.modules)));
        return gameApp;
    }

    /** 템플릿의 맵·스크립트·허용 도메인을 복사해 시작한다. 설명을 비우면 템플릿 설명을 쓴다. 비밀키는 복사하지 않는다. */
    @Transactional
    public GameApp createFromTemplate(Member owner, String title, String description, String template) {
        GameSample sample = gameSampleService.findTemplate(template);
        return create(owner, title, description.isBlank() ? sample.description() : description,
                sample.allowedHosts(), sample.place());
    }

    /**
     * 내 게임의 초안을 복사해 새 초안을 만든다. 상품·비밀키·저장값·발행한 버전은 복사하지 않는다.
     * 비공개 처리된 게임은 403-4. 버튼 한 번으로 같은 게임을 다시 공개하지 못하게 한다.
     */
    @Transactional
    public GameApp duplicate(Member actor, long id) {
        // 저장이나 비공개 처리와 겹치면 반쯤 바뀐 초안이나 막 숨겨진 게임이 복사될 수 있어, 발행처럼 잠그고 읽는다
        GameApp original = gameAppRepository.findWithLockById(id).get();
        original.checkOwner(actor);
        if (original.getStatus() == GameAppStatus.HIDDEN)
            throw new ServiceException("403-4", "운영자가 비공개로 바꾼 게임은 복제할 수 없습니다.");

        GameVersion draft = findVersion(id, GameVersion.DRAFT);
        return create(original.getOwner(), copyTitle(draft.getTitle()), draft.getDescription(),
                draft.getAllowedHosts(), toPlace(draft));
    }

    /** 제목이 길면 뒤를 잘라 " 복사본"까지 40자에 맞춘다. */
    private static String copyTitle(String title) {
        String suffix = " 복사본";
        int end = Math.min(title.length(), GameApp.MAX_TITLE_CHARS - suffix.length());
        if (Character.isHighSurrogate(title.charAt(end - 1))) end--; // 이모지를 반으로 자르지 않는다
        return title.substring(0, end) + suffix;
    }

    @Transactional(readOnly = true)
    public GameDraftDto findDraft(Member actor, long id) {
        GameApp gameApp = gameAppRepository.findById(id).get();
        gameApp.checkOwner(actor);
        return toDraftDto(gameApp, findVersion(id, GameVersion.DRAFT));
    }

    /** 주인이 발행한 버전들. 최근 {@value #MAX_LISTED_VERSIONS}개까지 */
    @Transactional(readOnly = true)
    public List<GameVersionDto> findPublishedVersions(Member actor, long id) {
        gameAppRepository.findById(id).get().checkOwner(actor);
        return gameVersionRepository.findPublished(id, Limit.of(MAX_LISTED_VERSIONS));
    }

    /** 주인이 발행한 버전 하나의 내용. 없는 버전이면 NoSuchElementException. 초안(0)은 findDraft로 본다 */
    @Transactional(readOnly = true)
    public GameDraftDto findPublishedVersion(Member actor, long id, int version) {
        GameApp gameApp = gameAppRepository.findById(id).get();
        gameApp.checkOwner(actor);
        if (version == GameVersion.DRAFT) throw new NoSuchElementException();
        return toDraftDto(gameApp, findVersion(id, version));
    }

    /**
     * 스크립트에 문법 오류가 있어도 저장은 하고, 오류를 함께 돌려준다. (쓰던 코드를 잃지 않게)
     *
     * @param baseSavedAt 고치기 시작한 초안의 savedAt. 지금 초안과 다르면 다른 곳에서 먼저 저장한 것이라 409-11. null이면 덮어쓴다
     */
    @Transactional
    public GameDraftDto saveDraft(Member actor, long id, String title, String description, List<String> allowedHosts,
                                  Place place, LocalDateTime baseSavedAt) {
        GameApp gameApp = gameAppRepository.findWithLockById(id).get();
        gameApp.checkOwner(actor);

        checkLimits(place);
        place.normalize();
        GameVersion draft = findVersion(id, GameVersion.DRAFT);
        checkNotSavedElsewhere(draft, baseSavedAt);
        draft.overwriteDraft(title.strip(), description.strip(), cleanHosts(allowedHosts),
                place.dimension, place.skyColor, objectMapper.writeValueAsString(place.parts), place.script,
                objectMapper.writeValueAsString(place.modules));
        gameApp.draftSaved(draft);

        return toDraftDto(gameApp, draft);
    }

    /** 그사이 바뀌었는지 보지 않고 지금 초안을 발행한다. */
    @Transactional
    public GameApp publish(Member actor, long id) {
        return publish(actor, id, null);
    }

    /**
     * 초안을 복사해 새 공개 버전을 만든다. 문법 오류가 있으면 400-9.
     *
     * @param baseSavedAt 발행하려는 초안의 savedAt. 지금 초안과 다르면 다른 곳에서 먼저 저장한 것이라 409-11. null이면 지금 초안을 발행한다
     */
    @Transactional
    public GameApp publish(Member actor, long id, LocalDateTime baseSavedAt) {
        GameApp gameApp = gameAppRepository.findWithLockById(id).get();
        gameApp.checkOwner(actor);

        GameVersion draft = findVersion(id, GameVersion.DRAFT);
        checkNotSavedElsewhere(draft, baseSavedAt);
        String scriptError = ServerScript.checkSyntax(draft.getScript(), readModules(draft));
        if (scriptError != null)
            throw new ServiceException("400-9", "스크립트 문법 오류가 있어 발행할 수 없습니다: " + scriptError);

        gameVersionRepository.save(draft.copyAs(gameApp.publish(draft)));
        return gameApp;
    }

    /** 제작자가 공개를 내린다. 커밋되면 열린 방도 닫힌다(RoomManager). 기록·저장값·버전은 그대로 둔다. */
    @Transactional
    public GameApp unpublish(Member actor, long id) {
        GameApp gameApp = gameAppRepository.findWithLockById(id).get();
        gameApp.checkOwner(actor);
        gameApp.unpublish();
        eventPublisher.publishEvent(new GameHiddenEvent(id));
        return gameApp;
    }

    /** 제작자가 내린 게임을 마지막 공개 버전 그대로 다시 공개한다. */
    @Transactional
    public GameApp republish(Member actor, long id) {
        GameApp gameApp = gameAppRepository.findWithLockById(id).get();
        gameApp.checkOwner(actor);
        gameApp.republish(findVersion(id, gameApp.getPublishedVersion()).getSavedAt());
        return gameApp;
    }

    /** 게임이 지워지지 않았는지 확인한다. 지우는 중이면 끝날 때까지 기다린다. 없으면 NoSuchElementException */
    @Transactional
    public void checkExists(long id) {
        gameAppRepository.findWithLockById(id).orElseThrow();
    }

    /**
     * 운영자 비공개 처리. 커밋되면 열린 방도 닫힌다(RoomManager). 운영자 확인은 /api/v1/adm/** 보안 규칙이 한다.
     * 신고에 할 수 있는 조치를 한 것이라, 처리되지 않은 신고도 함께 처리됨으로 넘긴다.
     */
    @Transactional
    public GameApp hide(long id) {
        GameApp gameApp = gameAppRepository.findWithLockById(id).get();
        gameApp.hide();
        gameReportRepository.resolveAll(id, LocalDateTime.now());
        eventPublisher.publishEvent(new GameHiddenEvent(id));
        return gameApp;
    }

    /** 운영자가 비공개를 푼다. */
    @Transactional
    public GameApp unhide(long id) {
        GameApp gameApp = gameAppRepository.findWithLockById(id).get();
        gameApp.unhide();
        return gameApp;
    }

    /** 운영자가 비공개로 바꾼 게임. 최근에 바뀐 순 */
    @Transactional(readOnly = true)
    public Page<GameApp> findHiddenPage(int page, int pageSize) {
        return gameAppRepository.findByStatus(GameAppStatus.HIDDEN, latestModifiedFirst(page, pageSize));
    }

    /** 제작자가 공개를 내린 게임({@link GameApp#isUnpublished()}). 최근에 바뀐 순 */
    @Transactional(readOnly = true)
    public Page<GameApp> findUnpublishedPage(int page, int pageSize) {
        return gameAppRepository.findByStatusAndPublishedVersionGreaterThan(
                GameAppStatus.DRAFT, 0, latestModifiedFirst(page, pageSize));
    }

    private static PageRequest latestModifiedFirst(int page, int pageSize) {
        return PageRequest.of(page - 1, pageSize, Sort.by(Sort.Direction.DESC, "modifiedAt", "id"));
    }

    /** 방 서버가 방을 열 때 쓰는 맵 + 스크립트. version 0은 초안(테스트 플레이)이다. */
    @Transactional(readOnly = true)
    public Place loadPlace(long id, int version) {
        return toPlace(findVersion(id, version));
    }

    /** 그 버전의 스크립트가 부를 수 있는 도메인. 방 서버가 {@link #loadPlace}와 같은 version으로 부른다. */
    @Transactional(readOnly = true)
    public List<String> findAllowedHosts(long id, int version) {
        return List.copyOf(findVersion(id, version).getAllowedHosts());
    }

    /** 초안을 마지막으로 저장한 시각. 테스트 플레이 방이 저장 전 초안을 계속 쓰지 않게 방 키에 넣는다 */
    @Transactional(readOnly = true)
    public LocalDateTime findDraftSavedAt(long id) {
        return findVersion(id, GameVersion.DRAFT).getSavedAt();
    }

    /** 게임 행을 잠근 뒤에 부른다. 잠그기 전에 보면 그사이 저장된 것을 놓친다 */
    private void checkNotSavedElsewhere(GameVersion draft, LocalDateTime baseSavedAt) {
        if (baseSavedAt != null && !baseSavedAt.equals(draft.getSavedAt()))
            throw new ServiceException("409-11", "다른 곳에서 먼저 저장한 내용이 있습니다.");
    }

    private GameVersion findVersion(long gameAppId, int version) {
        return gameVersionRepository.findByGameAppIdAndVersion(gameAppId, version).get();
    }

    private GameDraftDto toDraftDto(GameApp gameApp, GameVersion draft) {
        Place place = toPlace(draft);
        return new GameDraftDto(
                new GameAppDto(gameApp, draft),
                place,
                List.copyOf(draft.getAllowedHosts()),
                draft.getSavedAt(),
                ServerScript.checkSyntax(place.script, place.modules)
        );
    }

    private Place toPlace(GameVersion version) {
        Place place = new Place();
        place.dimension = version.getDimension();
        place.script = version.getScript();
        place.modules = readModules(version);
        if (version.getSkyColor() != null) place.skyColor = version.getSkyColor();
        place.parts = objectMapper.readValue(version.getPlaceJson(), new TypeReference<ArrayList<Part>>() {
        });
        return place;
    }

    private List<ScriptModule> readModules(GameVersion version) {
        if (version.getModulesJson() == null) return new ArrayList<>();
        return objectMapper.readValue(version.getModulesJson(), new TypeReference<ArrayList<ScriptModule>>() {
        });
    }

    private static void checkLimits(Place place) {
        // 필드 이름을 틀린 요청을 빈 값으로 저장하면, 있던 블록이나 코드가 오류 없이 사라진다
        if (place.parts == null) throw new ServiceException("400-1", "맵의 블록 목록(parts)이 없습니다.");
        if (place.script == null) throw new ServiceException("400-1", "맵의 스크립트(script)가 없습니다.");
        if (place.modules == null) throw new ServiceException("400-1", "맵의 모듈 목록(modules)이 없습니다.");
        if (!"2d".equals(place.dimension) && !"3d".equals(place.dimension))
            throw new ServiceException("400-1", "맵의 차원(dimension)은 2d나 3d여야 합니다.");

        if (place.parts.size() > Place.MAX_PARTS)
            throw new ServiceException("400-1", "블록은 %d개까지 놓을 수 있습니다.".formatted(Place.MAX_PARTS));

        List<ScriptModule> modules = place.modules;
        if (modules.size() > Place.MAX_MODULES)
            throw new ServiceException("400-1", "모듈은 %d개까지 만들 수 있습니다.".formatted(Place.MAX_MODULES));
        checkModules(modules);

        long chars = place.script.length();
        for (ScriptModule module : modules) chars += module.code().length();
        if (chars > Place.MAX_SCRIPT_CHARS)
            throw new ServiceException("400-1", "스크립트는 모듈까지 합쳐 %d자까지 쓸 수 있습니다.".formatted(Place.MAX_SCRIPT_CHARS));
    }

    private static void checkModules(List<ScriptModule> modules) {
        Set<String> names = new HashSet<>();
        for (ScriptModule module : modules) {
            if (module == null || !module.hasValidName())
                throw new ServiceException("400-1", "모듈 이름은 글자, 숫자, _, - 로 40자까지 쓸 수 있습니다. server와 runtime은 쓸 수 없습니다.");
            // 대소문자만 다른 이름은 잘못 부르기 쉬워서 같은 이름으로 본다
            if (!names.add(module.name().toLowerCase(Locale.ROOT)))
                throw new ServiceException("400-1", "같은 이름의 모듈이 있습니다: " + module.name());
            // 필드 이름을 틀린 요청을 빈 모듈로 저장하면, 게임을 열어 봐야 코드가 사라진 것을 안다
            if (module.code() == null)
                throw new ServiceException("400-1", "모듈의 코드(code)가 없습니다: " + module.name());
        }
    }

    /** 주소를 붙여 넣어도 도메인만 남긴다. 도메인이 아니면 조용히 버리지 않고 400-1로 알린다. */
    static List<String> cleanHosts(List<String> raw) {
        Set<String> hosts = new LinkedHashSet<>();
        for (String value : raw) {
            String host = value == null ? "" : value.strip().toLowerCase(Locale.ROOT)
                    .replaceFirst("^https?://", "")
                    .replaceFirst("/.*$", "");
            if (host.length() > 253 || !host.matches("[a-z0-9-]+(\\.[a-z0-9-]+)+"))
                throw new ServiceException("400-1", "허용 도메인 형식이 올바르지 않습니다: " + value);
            hosts.add(host);
        }
        if (hosts.size() > MAX_ALLOWED_HOSTS)
            throw new ServiceException("400-1", "허용 도메인은 %d개까지 등록할 수 있습니다.".formatted(MAX_ALLOWED_HOSTS));
        return List.copyOf(hosts);
    }
}
