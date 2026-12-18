package com.back.domain.game.game.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.repository.GameRepository;
import com.back.domain.member.member.entity.Member;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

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
}
