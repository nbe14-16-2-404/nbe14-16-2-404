package com.back.domain.play.game.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.datastore.DataStoreService;
import com.back.domain.play.game.dto.GameAppDto;
import com.back.domain.play.game.dto.GameDraftDto;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameAppStatus;
import com.back.domain.play.game.entity.GameVersion;
import com.back.domain.play.game.event.GameHiddenEvent;
import com.back.domain.play.game.place.Part;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.play.game.repository.GameVersionRepository;
import com.back.domain.play.game.sample.GameSample;
import com.back.domain.play.game.sample.GameSampleService;
import com.back.domain.play.script.ServerScript;
import com.back.domain.play.secret.GameSecretRepository;
import com.back.domain.shop.product.repository.ProductRepository;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 게임 만들기 → 초안 저장 → 발행. 없는 게임은 모두 404-1, 주인이 아니면 403-3. */
@Service
@RequiredArgsConstructor
public class GameAppService {
    static final int MAX_ALLOWED_HOSTS = 10;

    private final GameAppRepository gameAppRepository;
    private final GameVersionRepository gameVersionRepository;
    private final GameSampleService gameSampleService;
    private final GameSecretRepository gameSecretRepository;
    private final ProductRepository productRepository;
    private final DataStoreService dataStoreService;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public Page<GameApp> findPublishedPage(int page, int pageSize) {
        return gameAppRepository.findByStatus(
                GameAppStatus.PUBLISHED,
                PageRequest.of(page - 1, pageSize, Sort.by(Sort.Direction.DESC, "publishedAt", "id"))
        );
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
                place.dimension, objectMapper.writeValueAsString(place.parts), place.script));
        return gameApp;
    }

    /** 템플릿의 맵·스크립트·허용 도메인을 복사해 시작한다. 설명을 비우면 템플릿 설명을 쓴다. 비밀키는 복사하지 않는다. */
    @Transactional
    public GameApp createFromTemplate(Member owner, String title, String description, String template) {
        GameSample sample = gameSampleService.findTemplate(template);
        return create(owner, title, description.isBlank() ? sample.description() : description,
                sample.allowedHosts(), sample.place());
    }

    @Transactional(readOnly = true)
    public GameDraftDto findDraft(Member actor, long id) {
        GameApp gameApp = gameAppRepository.findById(id).get();
        gameApp.checkOwner(actor);
        return toDraftDto(gameApp, findVersion(id, GameVersion.DRAFT));
    }

    /** 스크립트에 문법 오류가 있어도 저장은 하고, 오류를 함께 돌려준다. (쓰던 코드를 잃지 않게) */
    @Transactional
    public GameDraftDto saveDraft(Member actor, long id, String title, String description, List<String> allowedHosts, Place place) {
        GameApp gameApp = gameAppRepository.findWithLockById(id).get();
        gameApp.checkOwner(actor);

        checkLimits(place);
        place.normalize();
        GameVersion draft = findVersion(id, GameVersion.DRAFT);
        draft.overwriteDraft(title.strip(), description.strip(), cleanHosts(allowedHosts),
                place.dimension, objectMapper.writeValueAsString(place.parts), place.script);
        gameApp.draftSaved(draft);

        return toDraftDto(gameApp, draft);
    }

    /** 초안을 복사해 새 공개 버전을 만든다. 문법 오류가 있으면 400-9. */
    @Transactional
    public GameApp publish(Member actor, long id) {
        GameApp gameApp = gameAppRepository.findWithLockById(id).get();
        gameApp.checkOwner(actor);

        GameVersion draft = findVersion(id, GameVersion.DRAFT);
        String scriptError = ServerScript.checkSyntax(draft.getScript());
        if (scriptError != null)
            throw new ServiceException("400-9", "스크립트 문법 오류가 있어 발행할 수 없습니다: " + scriptError);

        gameVersionRepository.save(draft.copyAs(gameApp.publish(draft)));
        return gameApp;
    }

    /**
     * 발행 전 게임을 초안·비밀키·저장값과 함께 지운다. 되돌릴 수 없다.
     * 발행했거나, 비공개 처리됐거나, 상품이 있거나, 테스트 플레이 중이면 409-7.
     * <p>
     * 게임 행을 잠그므로 그 사이의 저장·발행·비밀키·상품 등록은 기다렸다가 404-1이 된다.
     * 테스트 플레이 방은 저장소를 연 뒤 {@link #checkExists}로 같은 행을 잠가 확인하므로, 지운 게임의 방이 열리지 않는다.
     */
    @Transactional
    public void delete(Member actor, long id) {
        GameApp gameApp = gameAppRepository.findWithLockById(id).get();
        gameApp.checkOwner(actor);
        gameApp.checkDeletable();
        if (productRepository.existsByGameAppId(id))
            throw new ServiceException("409-7", "상품이 등록된 게임은 삭제할 수 없습니다.");
        if (dataStoreService.isOpen(id))
            throw new ServiceException("409-7", "테스트 플레이 중인 게임은 삭제할 수 없습니다. 플레이 창을 닫고 잠시 뒤 다시 시도해 주세요.");

        dataStoreService.deleteAll(id);
        gameSecretRepository.deleteByGameAppId(id);
        gameVersionRepository.delete(findVersion(id, GameVersion.DRAFT));
        gameAppRepository.delete(gameApp);
    }

    /** 게임이 지워지지 않았는지 확인한다. 지우는 중이면 끝날 때까지 기다린다. 없으면 NoSuchElementException */
    @Transactional
    public void checkExists(long id) {
        gameAppRepository.findWithLockById(id).orElseThrow();
    }

    /** 운영자 비공개 처리. 커밋되면 열린 방도 닫힌다(RoomManager). 운영자 확인은 /api/v1/adm/** 보안 규칙이 한다. */
    @Transactional
    public GameApp hide(long id) {
        GameApp gameApp = gameAppRepository.findWithLockById(id).get();
        gameApp.hide();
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
        return gameAppRepository.findByStatus(
                GameAppStatus.HIDDEN,
                PageRequest.of(page - 1, pageSize, Sort.by(Sort.Direction.DESC, "modifiedAt", "id"))
        );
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

    private GameVersion findVersion(long gameAppId, int version) {
        return gameVersionRepository.findByGameAppIdAndVersion(gameAppId, version).get();
    }

    private GameDraftDto toDraftDto(GameApp gameApp, GameVersion draft) {
        return new GameDraftDto(
                new GameAppDto(gameApp, draft),
                toPlace(draft),
                List.copyOf(draft.getAllowedHosts()),
                draft.getSavedAt(),
                ServerScript.checkSyntax(draft.getScript())
        );
    }

    private Place toPlace(GameVersion version) {
        Place place = new Place();
        place.dimension = version.getDimension();
        place.script = version.getScript();
        place.parts = objectMapper.readValue(version.getPlaceJson(), new TypeReference<ArrayList<Part>>() {
        });
        return place;
    }

    private static void checkLimits(Place place) {
        if (place.parts != null && place.parts.size() > Place.MAX_PARTS)
            throw new ServiceException("400-1", "블록은 %d개까지 놓을 수 있습니다.".formatted(Place.MAX_PARTS));
        if (place.script != null && place.script.length() > Place.MAX_SCRIPT_CHARS)
            throw new ServiceException("400-1", "스크립트는 %d자까지 쓸 수 있습니다.".formatted(Place.MAX_SCRIPT_CHARS));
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
