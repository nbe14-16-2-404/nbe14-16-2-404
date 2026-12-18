package com.back.domain.member.record.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.member.record.repository.MemberRecordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MemberRecordService {
    private final MemberRecordRepository memberRecordRepository;

    // 회원의 끝난 대전 목록. 최근에 끝난 순. page는 1부터 센다.
    @Transactional(readOnly = true)
    public Page<Game> findFinishedGames(long memberId, int page, int pageSize) {
        return memberRecordRepository.findByMemberIdAndStatus(
                memberId,
                GameStatus.FINISHED,
                PageRequest.of(page - 1, pageSize, Sort.by(Sort.Order.desc("endedAt"), Sort.Order.desc("id")))
        );
    }
}
