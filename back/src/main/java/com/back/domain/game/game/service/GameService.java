package com.back.domain.game.game.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.repository.GameRepository;
import com.back.domain.member.member.entity.Member;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class GameService {
    private final GameRepository gameRepository;

    public Game startForMember(Member member) {
        return gameRepository.save(Game.ofMember(member));
    }

    public Game startForGuest(String guestToken) {
        return gameRepository.save(Game.ofGuest(guestToken));
    }

    public Optional<Game> findById(long id) {
        return gameRepository.findById(id);
    }

    // 대전 주인 확인: 회원 대전은 회원 id가, 게스트 대전은 guestToken이 같아야 한다. 아니면 403-2
    public void checkOwner(Game game, Member actor, String guestToken) {
        if (game.isGuest()) {
            if (guestToken == null || !guestToken.equals(game.getGuestToken())) {
                throw new ServiceException("403-2", "본인의 대전이 아닙니다.");
            }

            return;
        }

        if (actor == null || actor.getId() != game.getMember().getId()) {
            throw new ServiceException("403-2", "본인의 대전이 아닙니다.");
        }
    }

    // 대전을 찾고 주인까지 확인한다. 대전이 없으면 404-1, 주인이 아니면 403-2
    public Game findOwnedById(long id, Member actor, String guestToken) {
        Game game = findById(id)
                .orElseThrow(() -> new ServiceException("404-1", "존재하지 않는 대전입니다."));

        checkOwner(game, actor, guestToken);

        return game;
    }
}
