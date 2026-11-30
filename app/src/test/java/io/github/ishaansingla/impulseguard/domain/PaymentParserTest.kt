package io.github.ishaansingla.impulseguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaymentParserTest {

    // ---- Real-world confirmations that must be caught ----------------------------------

    @Test fun `UPI paid confirmation`() = assertEquals(450, PaymentParser.parse("₹450 paid to Zomato"))

    @Test fun `bank debit SMS with Rs dot`() =
        assertEquals(1200, PaymentParser.parse("Rs.1200 debited from A/c XX1234 on 03-10 to AMAZON"))

    @Test fun `INR with space and paise rounds to nearest rupee`() =
        assertEquals(500, PaymentParser.parse("INR 499.50 spent on your credit card at MYNTRA"))

    @Test fun `paise below half rounds down`() =
        assertEquals(499, PaymentParser.parse("Paid ₹499.49 to Swiggy"))

    @Test fun `single paise digit means tens of paise`() =
        assertEquals(100, PaymentParser.parse("Paid ₹99.5 to Swiggy"))

    @Test fun `Indian digit grouping`() =
        assertEquals(100000, PaymentParser.parse("Payment of ₹1,00,000 successful"))

    @Test fun `western digit grouping`() =
        assertEquals(12500, PaymentParser.parse("You paid ₹12,500 to Croma"))

    @Test fun `space between symbol and amount`() = assertEquals(299, PaymentParser.parse("₹ 299 sent to Blinkit"))

    @Test fun `case insensitive keywords and currency`() =
        assertEquals(80, PaymentParser.parse("PAYMENT SUCCESSFUL: RS 80 TO CAFE"))

    @Test fun `transaction successful wording`() =
        assertEquals(649, PaymentParser.parse("Transaction successful. ₹649 to Swiggy Instamart"))

    // ---- Balance / limit amounts must be skipped, not mistaken for the spend ----------

    @Test fun `balance mentioned before the spend is skipped`() =
        assertEquals(450, PaymentParser.parse("Avl Bal ₹12,000. ₹450 debited for UPI txn"))

    @Test fun `balance after the spend is ignored`() =
        assertEquals(450, PaymentParser.parse("₹450 debited from a/c. Avl bal: ₹11,550"))

    @Test fun `credit limit is skipped`() =
        assertEquals(999, PaymentParser.parse("Available limit Rs 50,000. Rs 999 spent at Nykaa"))

    @Test fun `only a balance and no spend amount yields null`() =
        assertNull(PaymentParser.parse("Payment of bal ₹2,000"))

    // ---- Things that are NOT outgoing payments ----------------------------------------

    @Test fun `money received is not a purchase`() = assertNull(PaymentParser.parse("₹500 received from Rahul"))

    @Test fun `sent you is incoming`() = assertNull(PaymentParser.parse("Rahul sent you ₹500"))

    @Test fun `credited is incoming`() = assertNull(PaymentParser.parse("Rs 2000 credited to your account"))

    @Test fun `refund is not a purchase`() = assertNull(PaymentParser.parse("Refund of ₹450 paid back to source"))

    @Test fun `cashback is not a purchase`() = assertNull(PaymentParser.parse("You got ₹25 cashback on your payment of ₹500"))

    @Test fun `OTP message is not a purchase`() =
        assertNull(PaymentParser.parse("OTP 482913 for payment of Rs 1499 at AMAZON. Do not share."))

    @Test fun `collect request is not a purchase`() =
        assertNull(PaymentParser.parse("Payment request of ₹300 from Swiggy"))

    @Test fun `failed payment is not a purchase`() =
        assertNull(PaymentParser.parse("Payment of ₹450 to Zomato failed"))

    @Test fun `pending payment is not a purchase`() =
        assertNull(PaymentParser.parse("Payment of ₹450 is pending"))

    @Test fun `bill due reminder is not a purchase`() =
        assertNull(PaymentParser.parse("Payment of ₹1,200 due on 5 Oct"))

    @Test fun `future debit is not a purchase`() =
        assertNull(PaymentParser.parse("₹199 will be debited for your subscription"))

    @Test fun `quick-commerce promo is not a payment`() =
        assertNull(PaymentParser.parse("Get ₹100 off on your next purchase on Blinkit!"))

    @Test fun `flat discount promo is not a payment`() =
        assertNull(PaymentParser.parse("Flat ₹150 OFF on your first purchase above ₹499. Use code ZEP150"))

    @Test fun `coupon reminder is not a payment`() =
        assertNull(PaymentParser.parse("Your coupon worth ₹75 for any purchase expires tonight"))

    @Test fun `amount without any payment keyword`() = assertNull(PaymentParser.parse("Big sale! Everything under ₹499"))

    @Test fun `keyword without any amount`() = assertNull(PaymentParser.parse("Your order has been paid"))

    @Test fun `empty text`() = assertNull(PaymentParser.parse(""))

    // ---- Word-boundary regressions (substring matching used to misfire) --------------

    @Test fun `due inside a word does not block a real payment`() =
        assertEquals(320, PaymentParser.parse("Paid ₹320 to Fresh Produce Mart"))

    @Test fun `sent inside a word is not a payment keyword`() =
        assertNull(PaymentParser.parse("Your present for ₹500 is ready"))

    @Test fun `rs inside a word is not a currency`() =
        assertNull(PaymentParser.parse("Paid attention for 3 hrs 450 minutes"))

    // ---- Bounds ----------------------------------------------------------------------

    @Test fun `zero amount is rejected`() = assertNull(PaymentParser.parse("Paid ₹0 to merchant"))

    @Test fun `amount above cap is rejected`() = assertNull(PaymentParser.parse("Paid ₹10,00,001 to car dealer"))

    @Test fun `amount at cap is accepted`() = assertEquals(1000000, PaymentParser.parse("Paid ₹10,00,000 to car dealer"))

    @Test fun `absurdly long number does not overflow`() =
        assertNull(PaymentParser.parse("Paid ₹99999999999999999999999 to someone"))

    @Test fun `takes the first non-balance amount`() =
        assertEquals(100, PaymentParser.parse("Paid ₹100 to A and ₹200 to B"))
}
