package com.auroratms.paymentrefund;

import com.auroratms.error.ResourceNotFoundException;
import com.fasterxml.jackson.annotation.ObjectIdGenerators;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Transactional
@Slf4j
public class CartSessionService {

    @Autowired
    CartSessionRepository cartSessionRepository;

    // Sessions expire in 30 minutes if they are not completed
    private static final int EXPIRED_SESSION_TIMEOUT = 30;

    /**
     * Starts a session with a given start date & time
     *
     * @param paymentRefundFor what is this payment for
     * @param objectId tournament entry id or something else that this is a payment for
     * @param startDate start timestamp of session
     * @return
     */
    public CartSession startSession(PaymentRefundFor paymentRefundFor, long objectId, Date startDate) {
        CartSession cartSession = new CartSession();
        cartSession.setPaymentRefundFor(paymentRefundFor);
        ObjectIdGenerators.UUIDGenerator uuidGenerator = new ObjectIdGenerators.UUIDGenerator();
        UUID uuid = uuidGenerator.generateId(cartSession);
        cartSession.setSessionUUID(uuid.toString());
        cartSession.setSessionLastUpdate(startDate);
        cartSession.setObjectId(objectId);

        CartSession savedCartSession = cartSessionRepository.saveAndFlush(cartSession);
        log.info("Started cart session with id " + savedCartSession.getSessionUUID() + "  for object with id " + objectId);
        return savedCartSession;
    }

    /** Starts a session whose inactivity timeout expires at the supplied deadline. */
    public CartSession startSessionWithDeadline(PaymentRefundFor paymentRefundFor, long objectId, Date expirationDate) {
        Calendar lastUpdate = Calendar.getInstance();
        lastUpdate.setTime(expirationDate);
        lastUpdate.add(Calendar.MINUTE, -EXPIRED_SESSION_TIMEOUT);
        return startSession(paymentRefundFor, objectId, lastUpdate.getTime());
    }


    /**
     * updates a session
     *
     * @param sessionUUID
     */
    public CartSession updateSession(String sessionUUID) {
        CartSession cartSession = cartSessionRepository.findBySessionUUID(sessionUUID)
                .orElseThrow(() -> new ResourceNotFoundException("Unable to find cartSession with id " + sessionUUID));
        cartSession.setSessionLastUpdate(new Date());
        return cartSessionRepository.saveAndFlush(cartSession);
    }

    /**
     * finishes a session by removing it
     *
     * @param sessionUUID
     */
    public void finishSession(String sessionUUID) {
        log.info("Finishing cart session " + sessionUUID);
        cartSessionRepository.deleteBySessionUUID(sessionUUID);
    }

    /**
     * Finds sessions which have not been updated in the max session length time
     *
     * @return list of expired sessions
     */
    public List<CartSession> findExpiredSessions(PaymentRefundFor paymentRefundFor) {
        Calendar calendar = new GregorianCalendar();
        calendar.add(Calendar.MINUTE, (-1 * EXPIRED_SESSION_TIMEOUT));
        Date cutoffDateTime = calendar.getTime();
        return cartSessionRepository.findAllByPaymentRefundForAndSessionLastUpdateBeforeOrderBySessionLastUpdate(paymentRefundFor, cutoffDateTime);
    }

    public CartSession findSessionFor(PaymentRefundFor paymentRefundFor, long objectId) {
        log.info("Looking for cart session for " + paymentRefundFor + " for objectId " + objectId);
        return cartSessionRepository.findByPaymentRefundForAndObjectId(paymentRefundFor, objectId)
                .orElse(new CartSession());
    }

    /** Returns the same expiration instant used by {@link #findExpiredSessions(PaymentRefundFor)}. */
    public Date getExpirationDate(CartSession cartSession) {
        if (cartSession == null || cartSession.getSessionLastUpdate() == null) {
            return null;
        }
        Calendar expiration = Calendar.getInstance();
        expiration.setTime(cartSession.getSessionLastUpdate());
        expiration.add(Calendar.MINUTE, EXPIRED_SESSION_TIMEOUT);
        return expiration.getTime();
    }
}
