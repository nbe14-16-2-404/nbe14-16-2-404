package com.back.domain.word.word.dto;

import com.back.domain.word.word.entity.Word;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DictionaryEntry와 Word 사이의 변환(from, toWord)이 값을 빠짐없이 옮기는지 확인한다. (WORD-68)
 * 스프링 없이 객체만 만들어 확인하는 단위 테스트다.
 */
public class DictionaryEntryTest {
    @Test
    @DisplayName("from - Word의 모든 값을 사전 항목으로 옮긴다")
    void t1() {
        Word word = new Word("404765", "나무", "줄기나 가지가 목질로 된 여러해살이 식물.", "명사", "일반어", "");

        DictionaryEntry entry = DictionaryEntry.from(word);

        // 필드 하나씩이 아니라 레코드 전체를 비교한다. 레코드의 equals는 모든 필드를 비교하므로,
        // from에서 한 필드라도 빠지거나 자리가 바뀌면 여기서 깨진다.
        assertThat(entry).isEqualTo(
                new DictionaryEntry("404765", "나무", "줄기나 가지가 목질로 된 여러해살이 식물.", "명사", "일반어", "")
        );
    }

    @Test
    @DisplayName("from - 범주를 저장하기 전의 단어는 범주와 전문 분야가 null인 채로 옮기고, 쉬운 단어로 치지 않는다")
    void t2() {
        // 범주가 생기기 전에 저장된 단어 (사용자가 낸 단어, 오래된 캐시)
        Word word = new Word("T-1", "사과", "사과나무의 열매.", "명사");

        DictionaryEntry entry = DictionaryEntry.from(word);

        assertThat(entry.category()).isNull();
        assertThat(entry.specialty()).isNull();
        // 범주를 모르면 쉬움 난이도의 봇이 고르지 않는다. 변환하면서 범주가 엉뚱한 값으로 채워지지 않는지 확인한다.
        assertThat(entry.isEasy()).isFalse();
    }

    @Test
    @DisplayName("toWord - 사전 항목의 모든 값으로 아직 저장하지 않은 새 Word를 만든다")
    void t3() {
        DictionaryEntry entry = new DictionaryEntry("404765", "나무", "줄기나 가지가 목질로 된 여러해살이 식물.", "명사", "일반어", "식물");

        Word word = entry.toWord();

        // 저장은 부르는 쪽이 한다. 아직 저장하지 않았으므로 id가 정해지지 않았다.
        // (BaseEntity의 id는 기본형 long이라 저장 전에는 null이 아니라 0이다)
        assertThat(word.getId()).isZero();
        assertThat(word.getDictionaryCode()).isEqualTo("404765");
        assertThat(word.getName()).isEqualTo("나무");
        assertThat(word.getMeaning()).isEqualTo("줄기나 가지가 목질로 된 여러해살이 식물.");
        assertThat(word.getPartOfSpeech()).isEqualTo("명사");
        assertThat(word.getCategory()).isEqualTo("일반어");
        assertThat(word.getSpecialty()).isEqualTo("식물");
    }

    @Test
    @DisplayName("toWord → from - 갔다 돌아오면 처음 사전 항목과 같다")
    void t4() {
        DictionaryEntry entry = new DictionaryEntry("404765", "나무", "줄기나 가지가 목질로 된 여러해살이 식물.", "명사", "일반어", "식물");

        // 왕복 비교는 두 방향을 한 번에 지킨다. 필드가 늘었는데 from이나 toWord 중 한쪽만 고치면
        // 돌아온 값이 달라져서 여기서 깨진다. (필드마다 assert를 쓰면 새 필드의 검사를 빠뜨리기 쉽다)
        assertThat(DictionaryEntry.from(entry.toWord())).isEqualTo(entry);
    }

    private static DictionaryEntry generalWord(String name, String meaning) {
        return new DictionaryEntry("X-1", name, meaning, "명사", "일반어", "");
    }

    @Test
    @DisplayName("isObscure - 뜻풀이에 생몰년이 있으면 인명으로 보아 낯선 단어로 친다")
    void t5() {
        assertThat(generalWord("이이", "조선 중기의 문신ㆍ학자(1536~1584). 자는 숙헌.").isObscure()).isTrue();
        // 태어난 해나 죽은 해를 모르는 사람, 기원전 사람, 살아 있는 사람
        assertThat(generalWord("과문", "신라의 승려(?~?).").isObscure()).isTrue();
        assertThat(generalWord("과하", "고대 그리스의 철학자(B.C.384~B.C.322).").isObscure()).isTrue();
        assertThat(generalWord("과로", "미국의 가수(1946~ ).").isObscure()).isTrue();
        // 연도 뒤에 물음표가 붙은 추정 연도
        assertThat(generalWord("과민", "조선 중기의 화가(1564?~1615).").isObscure()).isTrue();
        assertThat(generalWord("과민", "조선 중기의 화가(1538~1593?).").isObscure()).isTrue();
        assertThat(generalWord("과민", "고대의 종교가(B.C.4?~A.D.30).").isObscure()).isTrue();
    }

    @Test
    @DisplayName("isObscure - 다른 단어를 가리키기만 하는 뜻풀이(방언, 북한어, 옛말, 잘못, →)면 낯선 단어로 친다")
    void t6() {
        assertThat(generalWord("가새", "‘가위’의 방언(경상, 전라).").isObscure()).isTrue();
        assertThat(generalWord("과줄", "‘과자’의 북한어.").isObscure()).isTrue();
        assertThat(generalWord("과질", "‘과실’의 옛말.").isObscure()).isTrue();
        assertThat(generalWord("설겆이", "‘설거지’의 잘못.").isObscure()).isTrue();
        assertThat(generalWord("설겆이", "→ 설거지.").isObscure()).isTrue();
    }

    @Test
    @DisplayName("isObscure - 평범한 뜻풀이는 낯선 단어로 치지 않는다")
    void t7() {
        assertThat(generalWord("나무", "줄기나 가지가 목질로 된 여러해살이 식물.").isObscure()).isFalse();
        // 괄호나 작은따옴표가 있어도 생몰년이나 가리키는 말이 아니면 걸리지 않는다.
        assertThat(generalWord("과자", "밀가루나 쌀가루 따위에 설탕, 우유(牛乳) 따위를 섞어 굽거나 튀긴 음식.").isObscure()).isFalse();
        assertThat(generalWord("과인", "임금이 자기를 낮추어 ‘나’의 뜻으로 이르던 말.").isObscure()).isFalse();
        // 준말과 높임말은 쉬운 단어가 많아서 거르지 않는다.
        assertThat(generalWord("맘", "‘마음’의 준말.").isObscure()).isFalse();
        // 뜻풀이가 없는 항목은 판단할 근거가 없으므로 낯선 단어로 치지 않는다.
        assertThat(generalWord("나무", null).isObscure()).isFalse();
    }

    @Test
    @DisplayName("isEasy - 일반어이고 짧아도 낯선 단어면 쉬운 단어로 치지 않는다")
    void t8() {
        assertThat(generalWord("나무", "줄기나 가지가 목질로 된 여러해살이 식물.").isEasy()).isTrue();
        // 검색 응답에 전문 분야(인명)가 오지 않아도 뜻풀이로 걸러진다.
        assertThat(generalWord("이이", "조선 중기의 문신ㆍ학자(1536~1584).").isEasy()).isFalse();
        assertThat(generalWord("설겆이", "→ 설거지.").isEasy()).isFalse();
    }

    @Test
    @DisplayName("isObscure - 괄호 안의 범위가 연도가 아니면 인명으로 보지 않는다")
    void t9() {
        assertThat(generalWord("과기", "정해진 기간(1~10일)을 넘김.").isObscure()).isFalse();
        assertThat(generalWord("과실", "한 가지에 여러 개(3~4개)씩 달리는 열매.").isObscure()).isFalse();
        // 앞이 세 자리 수여도 뒤에 단위가 붙으면 연도가 아니다.
        assertThat(generalWord("과반", "여러 사람(100~200명)이 모인 무리.").isObscure()).isFalse();
        // 기원전에 태어나 기원후에 죽은 사람
        assertThat(generalWord("과두", "고대 로마의 황제(B.C.63~A.D.14).").isObscure()).isTrue();
    }

    @Test
    @DisplayName("isObscure - 알려진 한계: 인명이 아니어도 연도 기간이 있으면 낯선 단어로 친다")
    void t10() {
        // 생몰년과 모양이 같아서 구분하지 못한다. 정규식을 바꿔 이 동작이 달라지면 여기서 알아챈다.
        assertThat(generalWord("과란", "두 나라 사이에 벌어진 전쟁(1950~1953).").isObscure()).isTrue();
        // 기원후 두 자리 연도의 생몰년은 놓친다.
        assertThat(generalWord("과로", "고대 로마의 황제(37~68).").isObscure()).isFalse();
    }
}
