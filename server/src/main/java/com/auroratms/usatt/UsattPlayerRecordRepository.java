package com.auroratms.usatt;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface UsattPlayerRecordRepository extends JpaRepository<UsattPlayerRecord, Long>, UsattPlayerRecordRepositoryCustom {

    UsattPlayerRecord getFirstByMembershipId(Long membershipId);

    UsattPlayerRecord getFirstByFirstNameAndLastName(String firstName, String lastName);

    UsattPlayerRecord getFirstByFirstNameIgnoreCaseAndLastNameIgnoreCase(String firstName, String lastName);

    List<UsattPlayerRecord> findAllByMembershipIdIn(Iterable<Long> ids);

    @Query(nativeQuery = true,
            value = "SELECT membership_id " +
                    "FROM usattplayerrecord " +
                    "WHERE NOT (membership_id BETWEEN 400000 AND 420000 " +
                    "AND membership_expiration_date IN (" +
                    "'2000-01-01 00:00:00.000000', '2021-03-07 11:15:43.111000')) " +
                    "ORDER BY membership_id")
    List<Long> findAllMembershipIds();

    List<UsattPlayerRecord> findAllByFirstNameOrLastName(String firstName, String lastName, Pageable pageable);

    List<UsattPlayerRecord> findAllByFirstNameAndLastName(String firstName, String lastName, Pageable pageable);

    boolean existsByFirstNameAndLastName(String firstName, String lastName);

    interface RatingProjection {
        Long getMembershipId();
        String getFirstName();
        String getLastName();
        int getTournamentRating();
        String getMemberGuid();
    }

    List<RatingProjection> findByLastNameInIgnoreCase(Collection<String> lastNames);

    List<RatingProjection> findAllByMemberGuidIsNotNull();

    // query for finding next available USATT membership id in our range of 400,000 to 500,000
    @Query(nativeQuery = true,
            value = "SELECT CASE" +
                    " WHEN EXISTS(" +
                    "         SELECT 1" +
                    "         FROM usattplayerrecord" +
                    "         WHERE usattplayerrecord.membership_id >= 400000" +
                    "           AND usattplayerrecord.membership_id <= 500000" +
                    "     )" +
                    "     THEN (" +
                    "     SELECT (MAX(usattplayerrecord.membership_id) + 1)" +
                    "     FROM usattplayerrecord" +
                    "     WHERE usattplayerrecord.membership_id >= 400000" +
                    "       AND usattplayerrecord.membership_id <= 500000" +
                    " )" +
                    " ELSE 400000" +
                    " END as next_id;"
    )
    Long assignNext();
}
