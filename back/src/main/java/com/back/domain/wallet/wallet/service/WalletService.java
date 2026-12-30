package com.back.domain.wallet.wallet.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.wallet.ledger.entity.LedgerEntry;
import com.back.domain.wallet.ledger.entity.LedgerEntryType;
import com.back.domain.wallet.ledger.repository.LedgerEntryRepository;
import com.back.domain.wallet.wallet.entity.Wallet;
import com.back.domain.wallet.wallet.entity.WalletOwnerType;
import com.back.domain.wallet.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Optional;

/**
 * 어의코인 지갑과 원장을 다루는 서비스.
 * <p>
 * 잔액을 바꾸는 길은 post 하나뿐이다. post는 지갑 잔액과 원장 한 줄을 같은 트랜잭션에서 함께 바꿔서,
 * 잔액이 항상 원장의 합과 같게 한다. (기획서 v2 4-3)
 * <p>
 * 잔액을 바꾸는 요청은 두 단계로 나눈다.
 * 1. 지갑이 없으면 만든다 (ensureWallet, 짧은 트랜잭션 하나).
 * 2. 지갑 행을 잠그고 잔액과 원장을 바꾼다 (트랜잭션 하나).
 * 1을 2 안에서 하지 않는 이유는 ensureWallet 주석에 있다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WalletService {
    private final WalletRepository walletRepository;
    private final LedgerEntryRepository ledgerEntryRepository;

    // 트랜잭션이 붙은 메서드를 같은 객체 안에서 부를 때 프록시를 거치려고 자기 자신을 받는다.
    // (같은 객체 안에서 this로 부르면 @Transactional이 적용되지 않는다)
    @Lazy
    @Autowired
    private WalletService self;

    /** 회원 지갑을 읽기만 한다. 아직 지갑이 없으면 비어 있다 (첫 거래 때 만든다). */
    @Transactional(readOnly = true)
    public Optional<Wallet> findByMember(Member member) {
        return walletRepository.findByOwnerTypeAndOwnerId(WalletOwnerType.MEMBER, member.getId());
    }

    /** 지갑의 원장을 최신 순으로 */
    @Transactional(readOnly = true)
    public List<LedgerEntry> findEntries(Wallet wallet) {
        return ledgerEntryRepository.findByWalletOrderByIdDesc(wallet);
    }

    /**
     * 회원의 거래 내역을 최신 순으로 한 쪽 읽는다. 아직 지갑이 없으면 빈 쪽이다 (읽기만 하므로 지갑을 만들지 않는다).
     *
     * @param page 1부터 센다
     */
    @Transactional(readOnly = true)
    public Page<LedgerEntry> findEntryPage(Member member, int page, int pageSize) {
        // id는 쓴 순서대로 커지므로 id 내림차순이 최신 순이다. (findByWalletOrderByIdDesc와 같은 기준)
        PageRequest pageable = PageRequest.of(page - 1, pageSize, Sort.by(Sort.Direction.DESC, "id"));

        return findByMember(member)
                .map(wallet -> ledgerEntryRepository.findByWallet(wallet, pageable))
                .orElseGet(() -> Page.empty(pageable));
    }

    /**
     * 운영자가 회원에게 코인을 지급한다. 원장에 GRANT 한 줄을 남긴다.
     * <p>
     * 트랜잭션 밖(컨트롤러)에서 부른다. 트랜잭션은 단계마다 안에서 연다 (클래스 주석).
     * 트랜잭션 안에서 부르면 IllegalStateException을 던진다 (requireNoTransaction).
     *
     * @param admin  지급한 운영자. 원장의 refId로 남긴다.
     * @param member 받는 회원
     * @param amount 지급할 코인. 양수여야 한다 (범위는 컨트롤러에서 검사).
     * @param memo   지급 사유
     * @return 지급 후의 회원 지갑
     */
    public Wallet grant(Member admin, Member member, long amount, String memo) {
        if (amount <= 0) throw new IllegalArgumentException("지급할 코인은 양수여야 합니다.");
        requireNoTransaction();

        ensureWallet(WalletOwnerType.MEMBER, member.getId());

        return self.grantToExistingWallet(admin, member, amount, memo);
    }

    /**
     * 트랜잭션 안에서 부르면 바로 실패시킨다. ensureWallet이 트랜잭션 밖에서 불려야 한다는 규칙을 주석이 아니라 코드로 지킨다.
     * 규칙을 어기면 운영에서 커넥션 풀이 멈추는 식으로 늦게 드러나므로, 테스트에서 바로 드러나게 한다.
     */
    private static void requireNoTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("지갑 잔액을 바꾸는 메서드는 트랜잭션 밖에서 불러야 합니다. (WalletService 클래스 주석)");
        }
    }

    /** grant 전용. 지갑이 이미 있어야 한다. */
    @Transactional
    public Wallet grantToExistingWallet(Member admin, Member member, long amount, String memo) {
        Wallet wallet = getWithLock(WalletOwnerType.MEMBER, member.getId());
        post(wallet, amount, LedgerEntryType.GRANT, admin.getId(), memo);

        log.info("코인 지급: 운영자 {} → 회원 {}, {}코인, 잔액 {}", admin.getId(), member.getId(), amount, wallet.getBalance());

        return wallet;
    }

    /**
     * 구매에 필요한 지갑을 미리 만든다. 구매 트랜잭션을 열기 전에 부른다 (클래스 주석의 1단계).
     *
     * @param sellerId 제작자의 회원 id. 플랫폼 상품이면 null
     */
    public void prepareForPurchase(long buyerId, Long sellerId) {
        requireNoTransaction();

        ensureWallet(WalletOwnerType.MEMBER, buyerId);
        if (sellerId != null) ensureWallet(WalletOwnerType.EARNING, sellerId);
        ensureWallet(WalletOwnerType.PLATFORM, Wallet.PLATFORM_OWNER_ID);
    }

    /**
     * 회원 지갑을 잠근다. 같은 회원의 구매를 한 번에 하나씩 처리하려고, 구매 트랜잭션의 맨 처음에 부른다.
     * <p>
     * MANDATORY: 트랜잭션 없이 부르면 실패한다. 따로 트랜잭션을 열면 이 메서드가 끝날 때 잠금이 풀려 버린다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockMemberWallet(long memberId) {
        getWithLock(WalletOwnerType.MEMBER, memberId);
    }

    /**
     * 구매 한 건의 코인을 옮기고 원장을 쓴다. 원장 금액의 합은 항상 0이다.
     * <p>
     * 모든 구매가 구매자 → 제작자 수익 → 플랫폼 순서로 잠근다. 순서가 같아야 서로를 기다리다 멈추지 않는다(교착 상태).
     * 플랫폼 지갑은 모든 구매가 함께 쓰므로, 잠그는 시간이 가장 짧게 마지막에 잠근다.
     *
     * @param sellerId     제작자의 회원 id. 플랫폼 상품이면 null
     * @param sellerAmount 제작자 몫. 0이면 원장에 쓰지 않는다.
     * @param fee          플랫폼 몫. 0이면 원장에 쓰지 않는다.
     * @param productName  원장 사유로 남길 상품 이름
     * @throws com.back.global.exception.ServiceException 잔액이 부족하면 400-8 (구매 트랜잭션 전체가 롤백된다)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void payForPurchase(
            long buyerId, Long sellerId, long sellerAmount, long fee, long purchaseId, String productName
    ) {
        Wallet buyerWallet = getWithLock(WalletOwnerType.MEMBER, buyerId);
        post(buyerWallet, -(sellerAmount + fee), LedgerEntryType.PURCHASE, purchaseId, productName);

        if (sellerAmount > 0) {
            Wallet earningWallet = getWithLock(WalletOwnerType.EARNING, sellerId);
            post(earningWallet, sellerAmount, LedgerEntryType.SALE, purchaseId, productName);
        }

        // 싼 상품은 수수료가 0이 될 수 있다. 0원 거래는 원장에 쓰지 않는다 (Wallet.changeBalance).
        if (fee > 0) {
            Wallet platformWallet = getWithLock(WalletOwnerType.PLATFORM, Wallet.PLATFORM_OWNER_ID);
            post(platformWallet, fee, LedgerEntryType.FEE, purchaseId, productName);
        }
    }

    /** 충전에 필요한 회원 지갑을 미리 만든다. 충전 트랜잭션을 열기 전에 부른다 (클래스 주석의 1단계). */
    public void prepareForCharge(long memberId) {
        requireNoTransaction();

        ensureWallet(WalletOwnerType.MEMBER, memberId);
    }

    /**
     * 결제가 승인된 코인을 회원 지갑에 넣는다. 원장에 CHARGE 한 줄을 남긴다.
     * <p>
     * MANDATORY: 결제 상태를 바꾸는 트랜잭션 안에서만 부를 수 있다. 따로 커밋되면 상태와 코인이 어긋날 수 있다.
     * 같은 결제로 두 번 부르지 않는 것은 결제 행을 잠그는 쪽(PaymentService)이 지킨다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void charge(long memberId, long coins, long paymentId) {
        if (coins <= 0) throw new IllegalArgumentException("충전할 코인은 양수여야 합니다.");

        Wallet wallet = getWithLock(WalletOwnerType.MEMBER, memberId);
        post(wallet, coins, LedgerEntryType.CHARGE, paymentId, null);
    }

    /**
     * 잔액을 바꾸고 원장 한 줄을 남긴다. 잔액을 바꾸는 유일한 곳이다.
     * 구매·충전·정산 기능도 이 메서드를 써야 한다.
     *
     * @param wallet getWithLock으로 잠근 지갑
     * @throws com.back.global.exception.ServiceException 잔액이 음수가 되면 400-8 (트랜잭션 전체가 롤백된다)
     */
    private LedgerEntry post(Wallet wallet, long amount, LedgerEntryType type, Long refId, String memo) {
        wallet.changeBalance(amount);
        return ledgerEntryRepository.save(new LedgerEntry(wallet, amount, type, refId, memo));
    }

    /**
     * 주인의 지갑을 잠그고 읽는다. 호출하는 쪽의 트랜잭션이 끝날 때까지 같은 지갑을 바꾸려는 다른 요청은 기다린다.
     * 지갑은 ensureWallet으로 미리 만들어 두어야 한다.
     */
    private Wallet getWithLock(WalletOwnerType ownerType, long ownerId) {
        return walletRepository.findWithLockByOwnerTypeAndOwnerId(ownerType, ownerId)
                .orElseThrow(() -> new IllegalStateException("지갑을 먼저 만들어야 합니다: " + ownerType + " " + ownerId));
    }

    /**
     * 지갑이 없으면 만든다. 이미 있으면 아무것도 하지 않는다.
     * <p>
     * 잔액을 바꾸는 트랜잭션 안에서 만들지 않는 이유:
     * 두 요청이 동시에 같은 회원의 첫 지갑을 만들면 한쪽은 유니크 제약 위반이 난다.
     * 위반이 난 트랜잭션은 롤백만 할 수 있는 상태가 되어, 그 안에서 하던 지급까지 실패한다.
     * 그래서 만들기는 짧은 트랜잭션(createWallet)으로 떼어 내고, 위반은 "다른 요청이 먼저 만들었다"로 보고 넘어간다.
     * <p>
     * 트랜잭션 밖에서 부른다. 바깥 트랜잭션이 DB 연결을 쥔 채로 createWallet이 연결을 하나 더 빌리면,
     * 동시 요청이 풀(운영 5개)의 연결을 모두 쥐고 서로 기다리다 멈출 수 있다.
     */
    private void ensureWallet(WalletOwnerType ownerType, long ownerId) {
        if (walletRepository.findByOwnerTypeAndOwnerId(ownerType, ownerId).isPresent()) return;

        try {
            self.createWallet(ownerType, ownerId);
        } catch (DataIntegrityViolationException e) {
            // 예외는 createWallet의 트랜잭션만 롤백시킨다.
            // 유니크 제약(같은 주인의 지갑) 위반이면 다른 요청이 먼저 만든 지갑이 있으니 그걸 쓰면 된다.
            // 다른 제약 위반(NOT NULL 등)이면 지갑이 없으므로, 원인이 가려지지 않게 원래 예외를 그대로 던진다.
            // 제약 이름은 DB마다 예외에 담기는 형식이 달라서, 이름 대신 지갑이 실제로 생겼는지로 판단한다.
            if (walletRepository.findByOwnerTypeAndOwnerId(ownerType, ownerId).isEmpty()) throw e;

            log.info("다른 요청이 같은 지갑을 먼저 만들었습니다: {} {}", ownerType, ownerId);
        }
    }

    /**
     * ensureWallet 전용. 지갑을 만들고 바로 커밋한다.
     * <p>
     * REQUIRES_NEW: 테스트처럼 바깥 트랜잭션 안에서 불려도 지갑 생성만 따로 커밋·롤백되게 한다.
     * 제약 위반을 여기서 잡지 않는 이유: 잡아도 이 트랜잭션은 이미 롤백 전용으로 표시되어 있어서,
     * 메서드가 정상으로 끝나면 커밋하려다 UnexpectedRollbackException이 난다.
     *
     * @throws DataIntegrityViolationException 다른 요청이 같은 지갑을 먼저 만들었으면
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createWallet(WalletOwnerType ownerType, long ownerId) {
        // default를 두지 않는다. 지갑 종류가 늘었는데 여기를 빠뜨리면 컴파일 오류로 알 수 있다.
        Wallet wallet = switch (ownerType) {
            case MEMBER -> Wallet.ofMember(ownerId);
            case EARNING -> Wallet.ofEarning(ownerId);
            case PLATFORM -> Wallet.ofPlatform();
        };

        // flush해서 유니크 제약 위반을 커밋 때가 아니라 여기서 바로 받는다.
        walletRepository.saveAndFlush(wallet);
    }
}
