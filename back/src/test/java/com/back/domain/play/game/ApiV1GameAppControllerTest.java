package com.back.domain.play.game;

import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.datastore.DataStoreEntry;
import com.back.domain.play.datastore.DataStoreEntryRepository;
import com.back.domain.play.datastore.DataStoreScope;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameVersion;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.place.ScriptModule;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.play.game.repository.GameVersionRepository;
import com.back.domain.play.game.sample.GameSample;
import com.back.domain.play.game.sample.GameSampleService;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.play.playcount.GamePlay;
import com.back.domain.play.playcount.GamePlayRepository;
import com.back.domain.play.secret.GameSecret;
import com.back.domain.play.secret.GameSecretRepository;
import com.back.domain.shop.product.service.ProductService;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiV1GameAppControllerTest {
    static final String URL = "/api/v1/game-apps";

    @Autowired
    MockMvc mvc;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    GameSampleService gameSampleService;
    @Autowired
    MemberService memberService;
    @Autowired
    GameAppRepository gameAppRepository;
    @Autowired
    GameVersionRepository gameVersionRepository;
    @Autowired
    GameSecretRepository gameSecretRepository;
    @Autowired
    DataStoreEntryRepository dataStoreEntryRepository;
    @Autowired
    GamePlayRepository gamePlayRepository;
    @Autowired
    ProductService productService;
    @Autowired
    EntityManager entityManager;

    /** user1이 만든, 아직 발행하지 않은 게임 */
    long gameId;

    @BeforeEach
    void setUp() {
        GameApp gameApp = gameAppService.create(
                memberService.findByUsername("user1").get(), "용암 탈출", "", Place.template("3d"));
        gameId = gameApp.getId();
    }

    ResultActions save(String script, String partsJson, String hostsJson) throws Exception {
        return mvc.perform(put(URL + "/" + gameId + "/draft").contentType(MediaType.APPLICATION_JSON).content("""
                {"title": "용암 탈출 2", "description": "설명", "allowedHosts": %s,
                 "place": {"dimension": "3d", "script": "%s", "parts": %s, "modules": []}}
                """.formatted(hostsJson, script, partsJson)));
    }

    ResultActions save(String script) throws Exception {
        return save(script, "[]", "[]");
    }

    @Test
    @DisplayName("공식 게임: 운영자가 만든 게임만 목록과 상세에서 official이 true다")
    void official() throws Exception {
        var admin = memberService.findByUsername("admin").get();
        long officialId = gameAppService.create(admin, "공식 끝말잇기", "", Place.template("3d")).getId();
        gameAppService.publish(admin, officialId);
        gameAppService.publish(memberService.findByUsername("user1").get(), gameId);

        mvc.perform(get(URL + "/" + officialId)).andExpect(jsonPath("$.data.official").value(true));
        mvc.perform(get(URL + "/" + gameId)).andExpect(jsonPath("$.data.official").value(false));
        mvc.perform(get(URL))
                .andExpect(jsonPath("$.data.content[?(@.id == %d)].official".formatted(officialId)).value(true))
                .andExpect(jsonPath("$.data.content[?(@.id == %d)].official".formatted(gameId)).value(false));
    }

    @Test
    @DisplayName("이름 검색: 공개 게임 중 이름에 검색어가 들어간 것만 최근 발행 순으로 준다")
    void search() throws Exception {
        var user1 = memberService.findByUsername("user1").get();
        for (String title : List.of("Zq점프 100%", "zQ점프 1000", "다른 게임"))
            gameAppService.publish(user1, gameAppService.create(user1, title, "Zq점프", Place.template("3d")).getId());
        gameAppService.create(user1, "Zq점프 발행 전", "", Place.template("3d"));
        long hiddenId = gameAppService.create(user1, "Zq점프 비공개", "", Place.template("3d")).getId();
        gameAppService.publish(user1, hiddenId);
        gameAppService.hide(hiddenId);

        mvc.perform(get(URL).param("kw", " zq점프 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].title", contains("zQ점프 1000", "Zq점프 100%")))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(2));
        mvc.perform(get(URL).param("kw", "zq점프").param("page", "2").param("pageSize", "1"))
                .andExpect(jsonPath("$.data.content[*].title", contains("Zq점프 100%")));
        // %와 _는 아무 글자가 아니라 그 글자 그대로 찾는다
        mvc.perform(get(URL).param("kw", "점프 100%"))
                .andExpect(jsonPath("$.data.content[*].title", contains("Zq점프 100%")));
        mvc.perform(get(URL).param("kw", "zq_프")).andExpect(jsonPath("$.data.content").isEmpty());
        mvc.perform(get(URL).param("kw", "zq\0점프")).andExpect(jsonPath("$.data.pageable.totalElements").value(2));
        // 공백뿐이면 전체 목록
        mvc.perform(get(URL).param("kw", "  ")).andExpect(jsonPath("$.data.content[*].title", hasItem("다른 게임")));
        mvc.perform(get(URL).param("kw", "가".repeat(41)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("만들기: 바닥판과 스폰이 있는 초안으로 시작하고 공개 목록에는 없다")
    @WithUserDetails("user2")
    void create() throws Exception {
        String created = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": " 새 게임 ", "dimension": "2d"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.data.title").value("새 게임"))
                .andExpect(jsonPath("$.data.dimension").value("2d"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.maxPlayers").value(12))
                .andReturn().getResponse().getContentAsString();

        // 바닥판만 잠긴 채로 시작한다
        mvc.perform(get(URL + "/" + JsonPath.<Integer>read(created, "$.data.id") + "/draft"))
                .andExpect(jsonPath("$.data.place.parts[*].locked", contains(true, false)));
        mvc.perform(get(URL)).andExpect(jsonPath("$.data.content[?(@.title == '새 게임')]").isEmpty());
        mvc.perform(get(URL + "/mine")).andExpect(jsonPath("$.data.content.length()").value(1));
    }

    @Test
    @DisplayName("만들기·내 게임 목록·최근 플레이한 게임·초안 조회: 비로그인 401-1")
    @WithAnonymousUser
    void createRequiresLogin() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": "a", "dimension": "3d"}"""))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
        mvc.perform(get(URL + "/mine")).andExpect(status().isUnauthorized());
        mvc.perform(get(URL + "/recent"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
        mvc.perform(get(URL + "/" + gameId + "/draft")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("만들기: 잘못된 차원·빈 제목 400-1")
    @WithUserDetails("user1")
    void createValidatesInput() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": " ", "dimension": "4d"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.msg").value(containsString("title-NotBlank")))
                .andExpect(jsonPath("$.msg").value(containsString("dimension-Pattern")));
    }

    @Test
    @DisplayName("템플릿으로 만들기: 맵·스크립트·허용 도메인이 복사되고, 복사본을 고쳐도 원본은 그대로다")
    @WithUserDetails("user1")
    void createFromTemplate() throws Exception {
        mvc.perform(get(URL + "/templates"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("word-chain"))
                .andExpect(jsonPath("$.data[0].title").value("끝말잇기 아레나"));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": "우리 반 끝말잇기", "template": "word-chain"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.title").value("우리 반 끝말잇기"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));

        GameSample original = gameSampleService.load("word-chain");
        gameId = gameAppService.findMyPage(memberService.findByUsername("user1").get(), 1, 1).getContent().getFirst().getId();
        mvc.perform(get(URL + "/" + gameId + "/draft"))
                .andExpect(jsonPath("$.data.place.script").value(original.place().script))
                .andExpect(jsonPath("$.data.place.parts.length()").value(original.place().parts.size()))
                // 끝말잇기는 사전을 korean API로 확인해서 허용 도메인이 없다
                .andExpect(jsonPath("$.data.allowedHosts.length()").value(0))
                .andExpect(jsonPath("$.data.scriptError").doesNotExist());

        save("print(1);").andExpect(status().isOk());
        assertThat(gameSampleService.load("word-chain").place().script).isEqualTo(original.place().script).isNotBlank();
        assertThat(gameSampleService.load("word-chain").place().parts).hasSameSizeAs(original.place().parts);
    }

    @Test
    @DisplayName("템플릿으로 만들기: 3D 점프맵도 목록에 나오고, 만들면 스크립트 오류가 없다")
    @WithUserDetails("user1")
    void createFromLavaJump() throws Exception {
        mvc.perform(get(URL + "/templates"))
                .andExpect(jsonPath("$.data[?(@.name == 'lava-jump')].title").value("용암 점프맵"));

        String created = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": "우리 반 점프맵", "template": "lava-jump"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.dimension").value("3d"))
                .andReturn().getResponse().getContentAsString();

        mvc.perform(get(URL + "/" + JsonPath.<Integer>read(created, "$.data.id") + "/draft"))
                .andExpect(jsonPath("$.data.place.parts.length()").value(gameSampleService.load("lava-jump").place().parts.size()))
                .andExpect(jsonPath("$.data.scriptError").doesNotExist());
    }

    @Test
    @DisplayName("템플릿으로 만들기: 설명을 비우면 템플릿 설명을 쓰고, 적으면 적은 설명을 쓴다")
    @WithUserDetails("user1")
    void createFromTemplateDescription() throws Exception {
        String original = gameSampleService.load("word-chain").description();
        assertThat(original).isNotBlank();

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": "a", "template": "word-chain"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.description").value(original));
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": "a", "description": "우리 반 규칙", "template": "word-chain"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.description").value("우리 반 규칙"));
    }

    @Test
    @DisplayName("템플릿으로 만들기: dimension을 같이 보내도 템플릿의 dimension을 쓴다")
    @WithUserDetails("user1")
    void createFromTemplateIgnoresDimension() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": "a", "template": "word-chain", "dimension": "2d"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.dimension").value("3d"));
    }

    @Test
    @DisplayName("만들기: 저장할 수 없는 크기의 맵·스크립트로는 만들 수 없다")
    void createRejectsOverLimit() {
        var owner = memberService.findByUsername("user1").get();
        Place longScript = gameSampleService.load("word-chain").place();
        longScript.script = "a".repeat(Place.MAX_SCRIPT_CHARS + 1);
        assertThatThrownBy(() -> gameAppService.create(owner, "a", "", longScript)).hasMessageContaining("스크립트는");

        Place manyParts = gameSampleService.load("word-chain").place();
        manyParts.parts = java.util.Collections.nCopies(Place.MAX_PARTS + 1, manyParts.parts.getFirst());
        assertThatThrownBy(() -> gameAppService.create(owner, "a", "", manyParts)).hasMessageContaining("블록은");
    }

    @Test
    @DisplayName("템플릿으로 만들기: 목록에 없는 이름이나 시작 맵을 안 고르면 400-1")
    @WithUserDetails("user1")
    void createRejectsUnknownTemplate() throws Exception {
        for (String body : new String[]{
                "{\"title\": \"a\", \"template\": \"../samples/word-chain\"}",
                "{\"title\": \"a\", \"template\": \"fade-obby\"}", // 샘플이지만 템플릿으로 공개하지 않음
                "{\"title\": \"a\"}"}) {
            mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.resultCode").value("400-1"));
        }
    }

    @Test
    @DisplayName("초안 저장: 다시 읽으면 같은 맵과 스크립트가 나온다")
    @WithUserDetails("user1")
    void saveAndLoadDraft() throws Exception {
        save("print(1);", """
                [{"id": "a", "name": "Lava", "position": [0, 1, 2], "size": [4, 1, 4], "color": "#ff0000", "layer": -3, "locked": true},
                 {"id": "a", "name": "같은 id", "position": [99999, 0, 0]}, {"id": "far", "layer": 99}, null]""", "[\"https://API.example.com/v1\"]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scriptError").doesNotExist());

        mvc.perform(get(URL + "/" + gameId + "/draft"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.game.title").value("용암 탈출 2"))
                .andExpect(jsonPath("$.data.place.script").value("print(1);"))
                .andExpect(jsonPath("$.data.place.parts.length()").value(3))
                .andExpect(jsonPath("$.data.place.parts[0].color").value("#ff0000"))
                .andExpect(jsonPath("$.data.place.parts[0].locked").value(true))
                .andExpect(jsonPath("$.data.place.parts[1].locked").value(false)) // 잠금이 생기기 전의 맵에는 값이 없다
                .andExpect(jsonPath("$.data.place.parts[*].layer", contains(-3, 0, 10))) // 그리는 순서도 마찬가지다
                .andExpect(jsonPath("$.data.place.parts[1].id").value(not("a")))
                .andExpect(jsonPath("$.data.place.parts[1].position[0]").value(5000.0))
                .andExpect(jsonPath("$.data.allowedHosts[0]").value("api.example.com"));
    }

    ResultActions saveFrom(String savedAt, String script) throws Exception {
        return mvc.perform(put(URL + "/" + gameId + "/draft").contentType(MediaType.APPLICATION_JSON).content("""
                {"title": "용암 탈출", "description": "", "allowedHosts": [], "baseSavedAt": "%s",
                 "place": {"dimension": "3d", "script": "%s", "parts": [], "modules": []}}
                """.formatted(savedAt, script)));
    }

    static String savedAt(ResultActions result) throws Exception {
        return JsonPath.read(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.data.savedAt");
    }

    @Test
    @DisplayName("초안 저장: 불러온 뒤 다른 곳에서 먼저 저장했으면 409-11이고 그 내용이 남는다. 자기가 이어서 저장하는 것은 된다")
    @WithUserDetails("user1")
    void saveConflict() throws Exception {
        String loaded = savedAt(mvc.perform(get(URL + "/" + gameId + "/draft")));

        String first = savedAt(saveFrom(loaded, "print(1)"));
        saveFrom(loaded, "print(2)")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-11"));

        // DB에서 다시 읽어도 저장 응답으로 준 시각과 같아야 이어서 저장할 수 있다
        entityManager.flush();
        entityManager.clear();
        mvc.perform(get(URL + "/" + gameId + "/draft")).andExpect(jsonPath("$.data.place.script").value("print(1)"));
        saveFrom(first, "print(3)").andExpect(status().isOk());

        // baseSavedAt을 보내지 않으면 덮어쓴다
        save("print(4)").andExpect(status().isOk()).andExpect(jsonPath("$.data.place.script").value("print(4)"));
    }

    @Test
    @DisplayName("초안 저장: 맵에 script, parts, modules 중 하나라도 빠졌으면 빈 값으로 덮어쓰지 않고 400-1이다. 빈 값을 보내면 저장한다")
    @WithUserDetails("user1")
    void placeWithoutField() throws Exception {
        saveModules("[{\"name\": \"shop\", \"code\": \"return 1;\"}]").andExpect(status().isOk());

        Map<String, String> wrongs = Map.of(
                "{\"parts\": []}", "맵의 스크립트(script)가 없습니다.",
                "{\"parts\": [], \"script\": null}", "맵의 스크립트(script)가 없습니다.",
                "{\"parts\": [], \"code\": \"print(2)\"}", "맵의 스크립트(script)가 없습니다.",
                "{\"script\": \"print(2)\"}", "맵의 블록 목록(parts)이 없습니다.",
                "{\"script\": \"print(2)\", \"parts\": null}", "맵의 블록 목록(parts)이 없습니다.",
                "{\"script\": \"print(2)\", \"parts\": []}", "맵의 모듈 목록(modules)이 없습니다.",
                "{\"script\": \"print(2)\", \"parts\": [], \"module\": []}", "맵의 모듈 목록(modules)이 없습니다.");
        for (var wrong : wrongs.entrySet()) {
            mvc.perform(put(URL + "/" + gameId + "/draft").contentType(MediaType.APPLICATION_JSON).content("""
                            {"title": "용암 탈출", "description": "", "allowedHosts": [], "place": %s}
                            """.formatted(wrong.getKey())))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.resultCode").value("400-1"))
                    .andExpect(jsonPath("$.msg").value(wrong.getValue()));
        }
        mvc.perform(get(URL + "/" + gameId + "/draft"))
                .andExpect(jsonPath("$.data.place.script").value("require('shop');"))
                .andExpect(jsonPath("$.data.place.parts[0].name").value("바닥"))
                .andExpect(jsonPath("$.data.place.modules[0].name").value("shop"));

        save("", "[]", "[]").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.place.script").value(""))
                .andExpect(jsonPath("$.data.place.parts").isEmpty())
                .andExpect(jsonPath("$.data.place.modules").isEmpty());
    }

    @Test
    @DisplayName("초안 저장: 맵의 dimension이 없거나 2d, 3d가 아니면 400-1이다. 2D 게임이 3D로 바뀌지 않는다")
    @WithUserDetails("user1")
    void placeWithWrongDimension() throws Exception {
        saveDimension("\"dimension\": \"2d\",").andExpect(status().isOk());

        for (String wrong : List.of("", "\"dimension\": null,", "\"dimension\": \"2D\",", "\"dimention\": \"2d\",")) {
            saveDimension(wrong)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.resultCode").value("400-1"))
                    .andExpect(jsonPath("$.msg").value("맵의 차원(dimension)은 2d나 3d여야 합니다."));
        }
        mvc.perform(get(URL + "/" + gameId + "/draft")).andExpect(jsonPath("$.data.place.dimension").value("2d"));
    }

    ResultActions saveDimension(String dimensionJson) throws Exception {
        return mvc.perform(put(URL + "/" + gameId + "/draft").contentType(MediaType.APPLICATION_JSON).content("""
                {"title": "용암 탈출", "description": "", "allowedHosts": [],
                 "place": {%s "script": "", "parts": [], "modules": []}}
                """.formatted(dimensionJson)));
    }

    ResultActions saveSky(String skyJson) throws Exception {
        return mvc.perform(put(URL + "/" + gameId + "/draft").contentType(MediaType.APPLICATION_JSON).content("""
                {"title": "용암 탈출", "description": "", "allowedHosts": [],
                 "place": {"dimension": "3d", %s "script": "", "parts": [{"id": "p1", "name": "바닥"}], "modules": []}}
                """.formatted(skyJson))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("배경색: 초안과 발행한 버전에 남는다. 색이 없거나 색이 아닌 값이거나 배경색이 생기기 전에 저장한 게임이면 하늘색이다")
    @WithUserDetails("user1")
    void skyColor() throws Exception {
        saveSky("\"skyColor\": \"#101030\",").andExpect(jsonPath("$.data.place.skyColor").value("#101030"));
        gameAppService.publish(memberService.findByUsername("user1").get(), gameId);

        for (String skyJson : List.of("", "\"skyColor\": null,", "\"skyColor\": \"red\",", "\"skyColor\": \"#10103\",", "\"skyColor\": 5,")) {
            saveSky(skyJson).andExpect(jsonPath("$.data.place.skyColor").value("#bfe3ff"));
        }

        ReflectionTestUtils.setField(gameVersionRepository.findByGameAppIdAndVersion(gameId, GameVersion.DRAFT).get(),
                "skyColor", null);
        mvc.perform(get(URL + "/" + gameId + "/draft"))
                .andExpect(jsonPath("$.data.place.skyColor").value("#bfe3ff"))
                .andExpect(jsonPath("$.data.place.parts[0].name").value("바닥"));
        mvc.perform(get(URL + "/" + gameId + "/versions/1"))
                .andExpect(jsonPath("$.data.place.skyColor").value("#101030"))
                .andExpect(jsonPath("$.data.place.parts[0].name").value("바닥"));
    }

    @Test
    @DisplayName("초안 저장: 도메인이 아닌 허용 도메인은 400-1")
    @WithUserDetails("user1")
    void saveRejectsBadHost() throws Exception {
        save("", "[]", "[\"localhost\"]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("주인이 아니면 초안 조회·저장·발행·공개 내리기·다시 공개 모두 403-3 (운영자도 마찬가지)")
    @WithUserDetails("admin")
    void onlyOwnerCanEdit() throws Exception {
        for (ResultActions result : new ResultActions[]{
                mvc.perform(get(URL + "/" + gameId + "/draft")),
                save("print('탈취');"),
                mvc.perform(post(URL + "/" + gameId + "/publish")),
                mvc.perform(post(URL + "/" + gameId + "/unpublish")),
                mvc.perform(post(URL + "/" + gameId + "/republish"))
        }) {
            result.andExpect(status().isForbidden()).andExpect(jsonPath("$.resultCode").value("403-3"));
        }
        assertThat(gameAppService.loadPlace(gameId, 0).script).doesNotContain("탈취");
    }

    @Test
    @DisplayName("발행: 공개되고, 그 뒤 초안을 고쳐도 발행본은 그대로다")
    @WithUserDetails("user1")
    void publish() throws Exception {
        mvc.perform(get(URL + "/" + gameId)).andExpect(status().isNotFound());

        save("print('v1');");
        mvc.perform(post(URL + "/" + gameId + "/publish"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.publishedVersion").value(1));
        save("print('v2 작업 중');");

        assertThat(gameAppService.loadPlace(gameId, 1).script).isEqualTo("print('v1');");
        assertThat(gameAppService.loadPlace(gameId, 0).script).isEqualTo("print('v2 작업 중');");

        mvc.perform(post(URL + "/" + gameId + "/publish")).andExpect(jsonPath("$.data.publishedVersion").value(2));
        assertThat(gameAppService.loadPlace(gameId, 1).script).isEqualTo("print('v1');");
    }

    ResultActions publishFrom(String savedAt) throws Exception {
        return mvc.perform(post(URL + "/" + gameId + "/publish").contentType(MediaType.APPLICATION_JSON)
                .content("{\"baseSavedAt\": \"%s\"}".formatted(savedAt)));
    }

    @Test
    @DisplayName("발행: 저장한 뒤 다른 곳에서 또 저장했으면 409-11이고 발행 버전이 그대로다. 지금 초안의 savedAt이면 발행된다")
    @WithUserDetails("user1")
    void publishConflict() throws Exception {
        String mine = savedAt(save("print('내 것');"));
        publishFrom(mine).andExpect(status().isOk()).andExpect(jsonPath("$.data.publishedVersion").value(1));

        String other = savedAt(save("print('다른 탭');"));
        publishFrom(mine)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-11"));
        mvc.perform(get(URL + "/" + gameId)).andExpect(jsonPath("$.data.publishedVersion").value(1));

        publishFrom(other).andExpect(status().isOk()).andExpect(jsonPath("$.data.publishedVersion").value(2));
    }

    @Test
    @DisplayName("발행한 버전: 주인은 목록과 그때의 내용을 볼 수 있다. 초안은 목록에 없고, 버전 0과 없는 버전은 404-1")
    @WithUserDetails("user1")
    void versions() throws Exception {
        mvc.perform(get(URL + "/" + gameId + "/versions")).andExpect(jsonPath("$.data").isEmpty());

        gameAppService.publish(memberService.findByUsername("user1").get(), gameId);
        save("print('v2');", "[]", "[\"a.com\"]");
        gameAppService.publish(memberService.findByUsername("user1").get(), gameId);
        save("print('작업 중');");

        mvc.perform(get(URL + "/" + gameId + "/versions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].version").value(2))
                .andExpect(jsonPath("$.data[0].title").value("용암 탈출 2"))
                .andExpect(jsonPath("$.data[0].publishedAt").isNotEmpty())
                .andExpect(jsonPath("$.data[1].version").value(1))
                .andExpect(jsonPath("$.data[1].title").value("용암 탈출"));

        mvc.perform(get(URL + "/" + gameId + "/versions/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.game.title").value("용암 탈출 2"))
                .andExpect(jsonPath("$.data.game.description").value("설명"))
                .andExpect(jsonPath("$.data.place.script").value("print('v2');"))
                .andExpect(jsonPath("$.data.allowedHosts[0]").value("a.com"));

        for (int version : List.of(0, 3))
            mvc.perform(get(URL + "/" + gameId + "/versions/" + version))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("발행한 버전: 맵과 모듈도 그 버전을 발행할 때의 것이다. 다른 버전이나 지금 초안과 섞이지 않는다")
    @WithUserDetails("user1")
    void versionPlace() throws Exception {
        for (String name : List.of("v1", "v2", "draft")) {
            mvc.perform(put(URL + "/" + gameId + "/draft").contentType(MediaType.APPLICATION_JSON).content("""
                            {"title": "게임", "description": "", "allowedHosts": [],
                             "place": {"dimension": "3d", "script": "// %1$s",
                                       "parts": [{"id": "%1$s-part", "name": "%1$s-part", "kind": "Part", "position": [1, 2, 3], "size": [4, 5, 6], "locked": true}],
                                       "modules": [{"name": "%1$s-module", "code": "// %1$s-module"}]}}
                            """.formatted(name)))
                    .andExpect(status().isOk());
            if (!name.equals("draft"))
                mvc.perform(post(URL + "/" + gameId + "/publish")).andExpect(status().isOk());
        }

        for (int version : List.of(1, 2)) {
            String name = "v" + version;
            mvc.perform(get(URL + "/" + gameId + "/versions/" + version))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.place.script").value("// " + name))
                    .andExpect(jsonPath("$.data.place.parts.length()").value(1))
                    .andExpect(jsonPath("$.data.place.parts[0].name").value(name + "-part"))
                    .andExpect(jsonPath("$.data.place.parts[0].size[2]").value(6))
                    .andExpect(jsonPath("$.data.place.parts[0].locked").value(true))
                    .andExpect(jsonPath("$.data.place.modules.length()").value(1))
                    .andExpect(jsonPath("$.data.place.modules[0].name").value(name + "-module"))
                    .andExpect(jsonPath("$.data.place.modules[0].code").value("// " + name + "-module"));
        }
    }

    @Test
    @DisplayName("발행한 버전: 공개된 게임이어도 주인이 아니면 볼 수 없다 (403-3)")
    @WithUserDetails("user2")
    void versionsRequireOwner() throws Exception {
        gameAppService.publish(memberService.findByUsername("user1").get(), gameId);

        for (String path : List.of("/versions", "/versions/1"))
            mvc.perform(get(URL + "/" + gameId + path))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.resultCode").value("403-3"));
    }

    @Test
    @DisplayName("발행 뒤 초안의 제목·설명을 고쳐도, 다시 발행하기 전에는 공개 정보가 그대로다")
    @WithUserDetails("user1")
    void draftTitleStaysPrivateUntilPublish() throws Exception {
        gameAppService.publish(memberService.findByUsername("user1").get(), gameId);
        save("").andExpect(jsonPath("$.data.game.title").value("용암 탈출 2")); // 에디터에는 고친 제목

        mvc.perform(get(URL + "/" + gameId))
                .andExpect(jsonPath("$.data.title").value("용암 탈출"))
                .andExpect(jsonPath("$.data.description").value(""));

        mvc.perform(post(URL + "/" + gameId + "/publish")).andExpect(status().isOk());
        mvc.perform(get(URL + "/" + gameId))
                .andExpect(jsonPath("$.data.title").value("용암 탈출 2"))
                .andExpect(jsonPath("$.data.description").value("설명"));
    }

    @Test
    @DisplayName("허용 도메인: 발행본에는 다시 발행해야 반영된다. 주소는 도메인만 남기고 중복은 합친다")
    @WithUserDetails("user1")
    void allowedHostsAreVersioned() throws Exception {
        save("", "[]", "[\"https://A.com/path\", \"a.com\"]").andExpect(status().isOk());
        gameAppService.publish(memberService.findByUsername("user1").get(), gameId);
        save("", "[]", "[\"b.com\"]").andExpect(status().isOk());

        assertThat(gameAppService.findAllowedHosts(gameId, 1)).containsExactly("a.com");
        assertThat(gameAppService.findAllowedHosts(gameId, 0)).containsExactly("b.com");
    }

    @Test
    @DisplayName("허용 도메인은 10개까지")
    @WithUserDetails("user1")
    void allowedHostsLimit() throws Exception {
        String ten = IntStream.range(0, 10).mapToObj("\"h%d.com\""::formatted).collect(Collectors.joining(","));
        save("", "[]", "[" + ten + "]").andExpect(status().isOk());
        save("", "[]", "[" + ten + ",\"h10.com\"]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("문법 오류: 저장은 되고 오류를 알려주지만, 발행은 400-9")
    @WithUserDetails("user1")
    void syntaxError() throws Exception {
        save("let a = ;")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scriptError").value(containsString("server.js")));

        mvc.perform(post(URL + "/" + gameId + "/publish"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-9"));
    }

    ResultActions saveModules(String modulesJson) throws Exception {
        return mvc.perform(put(URL + "/" + gameId + "/draft").contentType(MediaType.APPLICATION_JSON).content("""
                {"title": "모듈 게임", "description": "", "allowedHosts": [],
                 "place": {"dimension": "3d", "script": "require('shop');", "parts": [{"id": "p1", "name": "바닥"}], "modules": %s}}
                """.formatted(modulesJson)));
    }

    @Test
    @DisplayName("모듈: 초안에 저장되고 발행본에 복사된다. 모듈의 문법 오류도 알려주고 발행을 막는다")
    @WithUserDetails("user1")
    void scriptModules() throws Exception {
        saveModules("[{\"name\": \"shop\", \"code\": \"return 1;\"}, {\"name\": \"상점\", \"code\": \"\"}]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scriptError").doesNotExist());
        mvc.perform(post(URL + "/" + gameId + "/publish")).andExpect(status().isOk());

        saveModules("[{\"name\": \"shop\", \"code\": \"return ;;)\"}]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scriptError").value(containsString("(shop.js:1)")));
        mvc.perform(post(URL + "/" + gameId + "/publish")).andExpect(jsonPath("$.resultCode").value("400-9"));

        mvc.perform(get(URL + "/" + gameId + "/draft")).andExpect(jsonPath("$.data.place.modules[0].code").value("return ;;)"));
        assertThat(gameAppService.loadPlace(gameId, 1).modules)
                .containsExactly(new ScriptModule("shop", "return 1;"), new ScriptModule("상점", ""));
    }

    @Test
    @DisplayName("모듈 이름이 잘못됐거나 겹치거나, 합친 코드가 너무 길면 400-1")
    @WithUserDetails("user1")
    void scriptModulesLimit() throws Exception {
        String module = "{\"name\": \"%s\", \"code\": \"%s\"}";
        String half = "/".repeat(Place.MAX_SCRIPT_CHARS / 2);
        for (String modules : List.of(
                "null",
                module.formatted("", ""), module.formatted("a.b", ""), module.formatted("server", ""),
                module.formatted("shop", "") + "," + module.formatted("Shop", ""),
                module.formatted("a", half) + "," + module.formatted("b", half)
        )) {
            saveModules("[" + modules + "]")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.resultCode").value("400-1"));
        }
    }

    @Test
    @DisplayName("코드가 빠진 모듈은 빈 모듈로 저장하지 않고 400-1로 알려준다. 초안은 그대로다")
    @WithUserDetails("user1")
    void moduleWithoutCode() throws Exception {
        saveModules("[{\"name\": \"shop\", \"code\": \"return 1;\"}]").andExpect(status().isOk());

        for (String wrong : List.of("{\"name\": \"shop\", \"source\": \"return 2;\"}", "{\"name\": \"shop\", \"code\": null}")) {
            saveModules("[" + wrong + "]")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.resultCode").value("400-1"))
                    .andExpect(jsonPath("$.msg").value("모듈의 코드(code)가 없습니다: shop"));
        }

        mvc.perform(get(URL + "/" + gameId + "/draft")).andExpect(jsonPath("$.data.place.modules[0].code").value("return 1;"));
    }

    @Test
    @DisplayName("모듈 기능이 생기기 전에 저장한 게임(modules_json이 null)은 모듈 없이 열리고 발행된다")
    @WithUserDetails("user1")
    void gameWithoutModules() throws Exception {
        save("print(1);").andExpect(jsonPath("$.data.place.modules.length()").value(0));
        entityManager.flush();
        entityManager.createNativeQuery("update game_version set modules_json = null where game_app_id = " + gameId).executeUpdate();
        entityManager.clear();

        mvc.perform(get(URL + "/" + gameId + "/draft")).andExpect(jsonPath("$.data.place.modules.length()").value(0));
        mvc.perform(post(URL + "/" + gameId + "/publish")).andExpect(status().isOk());
        assertThat(gameAppService.loadPlace(gameId, 1).modules).isEmpty();
    }

    @Test
    @DisplayName("공개 목록·상세는 비로그인도 보지만 스크립트는 들어 있지 않다")
    @WithAnonymousUser
    void publicEndpoints() throws Exception {
        gameAppService.publish(memberService.findByUsername("user1").get(), gameId);

        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value(gameId))
                .andExpect(jsonPath("$.data.content[0].ownerName").value("유저1"));
        mvc.perform(get(URL + "/" + gameId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.place").doesNotExist())
                .andExpect(jsonPath("$.data.script").doesNotExist());
    }

    @Test
    @DisplayName("플레이 횟수와 인원은 내 게임 목록에만 있고, 공개 목록·상세에는 없다. 플레이가 없는 게임은 0이다")
    @WithUserDetails("user1")
    void playCounts() throws Exception {
        var owner = memberService.findByUsername("user1").get();
        gameAppService.publish(owner, gameId);
        long unplayedId = gameAppService.create(owner, "새 게임", "", Place.template("3d")).getId();
        for (String username : List.of("user2", "user3"))
            gamePlayRepository.save(new GamePlay(gameId, memberService.findByUsername(username).get().getId(), LocalDateTime.now()));
        gamePlayRepository.recordAgain(gameId, memberService.findByUsername("user2").get().getId(),
                LocalDateTime.now().plusDays(1), LocalDateTime.now().plusHours(1));

        mvc.perform(get(URL + "/mine"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value(unplayedId))
                .andExpect(jsonPath("$.data.content[0].plays").value(0))
                .andExpect(jsonPath("$.data.content[0].players").value(0))
                .andExpect(jsonPath("$.data.content[1].id").value(gameId))
                .andExpect(jsonPath("$.data.content[1].title").value("용암 탈출"))
                .andExpect(jsonPath("$.data.content[1].plays").value(3))
                .andExpect(jsonPath("$.data.content[1].players").value(2));

        mvc.perform(get(URL + "/" + gameId)).andExpect(jsonPath("$.data.plays").doesNotExist());
        mvc.perform(get(URL)).andExpect(jsonPath("$.data.content[0].plays").doesNotExist());
    }

    @Test
    @DisplayName("최근 플레이한 게임: 내가 플레이한 공개 게임만 마지막 플레이 시각 순으로 6개까지 준다. 비공개 게임이 자리를 차지하지 않는다")
    @WithUserDetails("user2")
    void recentGames() throws Exception {
        mvc.perform(get(URL + "/recent")).andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());

        var owner = memberService.findByUsername("user1").get();
        long playerId = memberService.findByUsername("user2").get().getId();
        LocalDateTime start = LocalDateTime.of(2026, 1, 1, 12, 0);
        for (int i = 1; i <= 8; i++) {
            long id = gameAppService.create(owner, "게임" + i, "", Place.template("3d")).getId();
            gameAppService.publish(owner, id);
            // 먼저 만든 게임일수록 나중에 플레이했다
            gamePlayRepository.save(new GamePlay(id, playerId, start.minusDays(i)));
            if (i == 1) gameAppService.hide(id);
        }
        gameAppService.publish(owner, gameId);
        gamePlayRepository.save(new GamePlay(gameId, memberService.findByUsername("user3").get().getId(), start));

        mvc.perform(get(URL + "/recent"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data[*].title", contains("게임2", "게임3", "게임4", "게임5", "게임6", "게임7")))
                .andExpect(jsonPath("$.data[0].ownerName").value(owner.getName()))
                .andExpect(jsonPath("$.data[0].playingCount").value(0));
    }

    @Test
    @DisplayName("비공개 처리: 운영자만 할 수 있고, 목록·상세에서 빠지고, 다시 발행하면 403-4")
    @WithUserDetails("admin")
    void hide() throws Exception {
        var owner = memberService.findByUsername("user1").get();
        gameAppService.publish(owner, gameId);

        mvc.perform(post("/api/v1/adm/game-apps/" + gameId + "/hide")).andExpect(status().isOk());

        mvc.perform(get(URL + "/" + gameId)).andExpect(status().isNotFound());
        mvc.perform(get(URL)).andExpect(jsonPath("$.data.content[?(@.id == %d)]".formatted(gameId)).isEmpty());
        assertThatThrownBy(() -> gameAppService.publish(owner, gameId))
                .hasMessageContaining("403-4");
    }

    @Test
    @DisplayName("복제: 저장한 초안의 맵·스크립트·모듈·허용 도메인으로 발행 전 게임을 만든다. 비밀키·저장값·상품은 복사하지 않고, 복사본을 고쳐도 원본은 그대로다")
    @WithUserDetails("user1")
    void duplicate() throws Exception {
        long originalId = gameId;
        gameAppService.publish(memberService.findByUsername("user1").get(), originalId);
        mvc.perform(put(URL + "/" + originalId + "/draft").contentType(MediaType.APPLICATION_JSON).content("""
                {"title": "%s😀나머지", "description": "설명", "allowedHosts": ["api.example.com"],
                 "place": {"dimension": "2d", "skyColor": "#101030", "script": "print(1);", "parts": [{"id": "p1", "name": "바닥"}],
                           "modules": [{"name": "score", "code": "module.exports = 1;"}]}}
                """.formatted("가".repeat(35)))).andExpect(status().isOk());
        gameSecretRepository.save(new GameSecret(gameAppRepository.findById(originalId).get(), "KEY", "암호문"));
        dataStoreEntryRepository.save(new DataStoreEntry(originalId, DataStoreScope.DRAFT, "점수", "1"));
        productService.registerGameProduct(memberService.findByUsername("user1").get(), originalId, "PASS", "이용권", 50);

        mvc.perform(post(URL + "/" + originalId + "/duplicate"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.data.title").value("가".repeat(35) + " 복사본")) // 40자에 맞추되 이모지를 반으로 자르지 않는다
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.publishedVersion").value(0));

        gameId = gameAppService.findMyPage(memberService.findByUsername("user1").get(), 1, 1).getContent().getFirst().getId();
        assertThat(gameId).isNotEqualTo(originalId);
        mvc.perform(get(URL + "/" + gameId + "/draft"))
                .andExpect(jsonPath("$.data.game.description").value("설명"))
                .andExpect(jsonPath("$.data.place.dimension").value("2d"))
                .andExpect(jsonPath("$.data.place.skyColor").value("#101030"))
                .andExpect(jsonPath("$.data.place.script").value("print(1);"))
                .andExpect(jsonPath("$.data.place.parts[0].name").value("바닥"))
                .andExpect(jsonPath("$.data.place.modules[0].code").value("module.exports = 1;"))
                .andExpect(jsonPath("$.data.allowedHosts[0]").value("api.example.com"));
        assertThat(gameSecretRepository.findByGameAppIdOrderByName(gameId)).isEmpty();
        assertThat(dataStoreEntryRepository.findByGameAppIdAndScope(gameId, DataStoreScope.DRAFT)).isEmpty();
        assertThat(productService.findMyGameProducts(memberService.findByUsername("user1").get(), gameId)).isEmpty();

        save("print(2);").andExpect(status().isOk());
        mvc.perform(get(URL + "/" + originalId + "/draft")).andExpect(jsonPath("$.data.place.script").value("print(1);"));
    }

    @Test
    @DisplayName("복제: 주인이 아니면 운영자라도 403-3, 없는 게임은 404-1")
    @WithUserDetails("admin")
    void duplicateRequiresOwner() throws Exception {
        mvc.perform(post(URL + "/" + gameId + "/duplicate"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-3"));
        mvc.perform(post(URL + "/" + Long.MAX_VALUE + "/duplicate"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("복제: 비공개 처리된 게임은 403-4")
    @WithUserDetails("user1")
    void duplicateHidden() throws Exception {
        gameAppService.publish(memberService.findByUsername("user1").get(), gameId);
        gameAppService.hide(gameId);

        mvc.perform(post(URL + "/" + gameId + "/duplicate"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-4"));
    }

    @Test
    @DisplayName("공개 내리기: 목록·상세·상점에서 빠지고, 다시 공개하면 마지막 공개 버전과 발행 시각이 그대로 돌아온다. 이미 그 상태면 그대로다")
    @WithUserDetails("user1")
    void unpublishAndRepublish() throws Exception {
        var owner = memberService.findByUsername("user1").get();
        productService.registerGameProduct(owner, gameId, "PASS", "이용권", 50);
        gameAppService.publish(owner, gameId);
        long laterId = gameAppService.create(owner, "나중에 발행한 게임", "", Place.template("3d")).getId();
        gameAppService.publish(owner, laterId);

        for (int i = 0; i < 2; i++) {
            mvc.perform(post(URL + "/" + gameId + "/unpublish"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("DRAFT"))
                    .andExpect(jsonPath("$.data.publishedVersion").value(1));
        }
        mvc.perform(get(URL + "/" + gameId)).andExpect(status().isNotFound());
        mvc.perform(get(URL)).andExpect(jsonPath("$.data.content[?(@.id == %d)]".formatted(gameId)).isEmpty());
        mvc.perform(get("/api/v1/products")).andExpect(jsonPath("$.data.content[?(@.gameAppId == %d)]".formatted(gameId)).isEmpty());
        save("print('작업 중');").andExpect(status().isOk()); // 제목도 '용암 탈출 2'로 바뀐다

        for (int i = 0; i < 2; i++) {
            mvc.perform(post(URL + "/" + gameId + "/republish"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                    .andExpect(jsonPath("$.data.publishedVersion").value(1))
                    .andExpect(jsonPath("$.data.title").value("용암 탈출"));
        }
        mvc.perform(get(URL)) // 다시 공개해도 나중에 발행한 게임보다 앞으로 오지 않는다
                .andExpect(jsonPath("$.data.content[0].id").value(laterId))
                .andExpect(jsonPath("$.data.content[1].id").value(gameId));
        mvc.perform(get("/api/v1/products")).andExpect(jsonPath("$.data.content[?(@.gameAppId == %d)]".formatted(gameId)).isNotEmpty());
    }

    @Test
    @DisplayName("공개를 내린 게임: 새로 발행하면 다음 버전으로 다시 공개되고, 발행한 적이 있으므로 삭제는 409-8")
    @WithUserDetails("user1")
    void publishAfterUnpublish() throws Exception {
        var owner = memberService.findByUsername("user1").get();
        gameAppService.publish(owner, gameId);
        gameAppService.unpublish(owner, gameId);

        mvc.perform(delete(URL + "/" + gameId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-8"));
        mvc.perform(post(URL + "/" + gameId + "/publish"))
                .andExpect(jsonPath("$.data.publishedVersion").value(2))
                .andExpect(jsonPath("$.data.publishedAt").isNotEmpty());
        mvc.perform(get(URL + "/" + gameId)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("공개 내리기·다시 공개: 발행한 적 없으면 400-1, 운영자가 비공개로 바꿨으면 403-4, 없는 게임은 404-1")
    @WithUserDetails("user1")
    void unpublishRejected() throws Exception {
        for (String action : List.of("/unpublish", "/republish")) {
            mvc.perform(post(URL + "/" + gameId + action))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.resultCode").value("400-1"));
            mvc.perform(post(URL + "/" + Long.MAX_VALUE + action))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.resultCode").value("404-1"));
        }

        gameAppService.publish(memberService.findByUsername("user1").get(), gameId);
        gameAppService.hide(gameId);
        for (String action : List.of("/unpublish", "/republish")) {
            mvc.perform(post(URL + "/" + gameId + action))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.resultCode").value("403-4"));
        }
    }

    @Test
    @DisplayName("삭제: 발행 전 게임을 초안·허용 도메인·비밀키·저장값과 함께 지우고, 다른 게임의 것은 남긴다")
    @WithUserDetails("user1")
    void deleteDraftGame() throws Exception {
        var owner = memberService.findByUsername("user1").get();
        long otherId = gameAppService.create(owner, "남길 게임", "", Place.template("3d")).getId();
        save("", "[]", "[\"example.com\"]").andExpect(status().isOk());
        for (long id : new long[]{gameId, otherId}) {
            gameSecretRepository.save(new GameSecret(gameAppRepository.findById(id).get(), "KEY", "암호문"));
            dataStoreEntryRepository.save(new DataStoreEntry(id, DataStoreScope.DRAFT, "점수", "1"));
        }

        mvc.perform(delete(URL + "/" + gameId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"));
        entityManager.flush(); // 남은 참조가 있으면 여기서 외래 키 오류가 난다
        entityManager.clear();

        mvc.perform(get(URL + "/" + gameId + "/draft")).andExpect(status().isNotFound());
        assertThat(gameSecretRepository.findByGameAppIdOrderByName(gameId)).isEmpty();
        assertThat(dataStoreEntryRepository.findByGameAppIdAndScope(gameId, DataStoreScope.DRAFT)).isEmpty();

        mvc.perform(get(URL + "/" + otherId + "/draft")).andExpect(status().isOk());
        assertThat(gameSecretRepository.findByGameAppIdOrderByName(otherId)).hasSize(1);
        assertThat(dataStoreEntryRepository.findByGameAppIdAndScope(otherId, DataStoreScope.DRAFT)).hasSize(1);
    }

    @Test
    @DisplayName("삭제: 주인이 아니면 운영자라도 403-3, 없는 게임은 404-1")
    @WithUserDetails("admin")
    void deleteRequiresOwner() throws Exception {
        mvc.perform(delete(URL + "/" + gameId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-3"));
        mvc.perform(delete(URL + "/" + Long.MAX_VALUE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("삭제: 비로그인 401-1")
    @WithAnonymousUser
    void deleteRequiresLogin() throws Exception {
        mvc.perform(delete(URL + "/" + gameId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
    }

    @Test
    @DisplayName("삭제: 발행한 게임과 비공개 처리된 게임은 409-8")
    @WithUserDetails("user1")
    void deletePublished() throws Exception {
        gameAppService.publish(memberService.findByUsername("user1").get(), gameId);
        mvc.perform(delete(URL + "/" + gameId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-8"));

        gameAppService.hide(gameId);
        mvc.perform(delete(URL + "/" + gameId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-8"));
    }

    @Test
    @DisplayName("삭제: 상품이 등록된 게임은 발행 전이어도 409-8")
    @WithUserDetails("user1")
    void deleteWithProduct() throws Exception {
        productService.registerGameProduct(
                memberService.findByUsername("user1").get(), gameId, "PASS", "이용권", 50);

        mvc.perform(delete(URL + "/" + gameId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-8"))
                .andExpect(jsonPath("$.msg").value(containsString("상품")));
    }
}
