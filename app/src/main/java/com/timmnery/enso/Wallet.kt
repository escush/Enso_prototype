package com.timmnery.enso

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mozilla.components.ExperimentalAndroidComponentsApi
import mozilla.components.concept.engine.preferences.Branch
import mozilla.components.concept.storage.Address
import mozilla.components.concept.storage.CreditCard
import mozilla.components.concept.storage.NewCreditCardFields
import mozilla.components.concept.storage.UpdatableAddressFields
import mozilla.components.concept.storage.UpdatableCreditCardFields
import mozilla.components.lib.dataprotect.SecureAbove22Preferences
import mozilla.components.service.sync.autofill.AutofillCreditCardsAddressesStorage
import mozilla.components.service.sync.autofill.DefaultCreditCardValidationDelegate
import mozilla.components.service.sync.autofill.GeckoCreditCardsAddressesStorageDelegate
import mozilla.components.support.base.log.Log
import mozilla.components.support.utils.creditCardIIN
import mozilla.components.support.utils.validateCreditCardNumber

/** 카드와 주소. 카드 번호는 암호화해서 앱 안에만 두고, 보안 코드(CVC)는 저장하지 않아요. */
class Wallet(private val core: Core, prefs: Lazy<SecureAbove22Preferences>) {
    val store = lazy { AutofillCreditCardsAddressesStorage(core.app, prefs) }
    val check by lazy { DefaultCreditCardValidationDelegate(store) }
    private val safe get() = core.local.value.safe
    val delegate by lazy { GeckoCreditCardsAddressesStorageDelegate(store, check, isCreditCardAutofillEnabled = { safe.cards }, isAddressAutofillEnabled = { safe.addresses }) }

    /** 엔진은 한국을 주소 자동 입력 지원 나라로 치지 않아서, 어느 나라에서든 켜지게 해요. */
    @OptIn(ExperimentalAndroidComponentsApi::class)
    fun start() {
        fun set(name: String, value: String) = core.engine.setBrowserPref(name, value, Branch.USER, {}, { Log.log(Log.Priority.WARN, "enso", it, "pref") })
        set("extensions.formautofill.addresses.supported", "on")
        set("extensions.formautofill.addresses.supportedCountries", "US,CA,GB,FR,DE,BR,ES,JP,AT,IN,IT,PL,AU,NL,KR")
        set("extensions.formautofill.creditCards.supported", "on")
    }

    suspend fun cards(): List<CreditCard> = store.value.getAllCreditCards().sortedByDescending { it.timeLastModified }
    suspend fun addresses(): List<Address> = store.value.getAllAddresses().sortedByDescending { it.timeLastModified }
    suspend fun card(id: String) = store.value.getCreditCard(id)
    suspend fun address(id: String) = store.value.getAddress(id)
    suspend fun dropCard(id: String) = store.value.deleteCreditCard(id)
    suspend fun dropAddress(id: String) = store.value.deleteAddress(id)

    suspend fun save(id: String?, number: String, month: Int, year: Int, name: String) {
        val type = number.creditCardIIN()?.creditCardIssuerNetwork?.name.orEmpty()
        if (id == null) store.value.addCreditCard(NewCreditCardFields(name, number, month.toLong(), year.toLong(), type, null))
        else store.value.updateCreditCard(id, UpdatableCreditCardFields(name, number, month.toLong(), year.toLong(), type, null))
    }

    suspend fun save(id: String?, a: UpdatableAddressFields) { if (id == null) store.value.addAddress(a) else store.value.updateAddress(id, a) }

    /** 엔진이 넣은 다음, 한국 사이트에서 빠지는 칸(받는 분, 상세 주소, 나뉜 전화번호)을 마저 채워요. */
    fun finish(a: Address) = core.scope.launch { delay(450); core.page.address(a, false) }

    companion object {
        fun digits(s: String) = s.filter(Char::isDigit)
        fun valid(number: String) = number.length in 13..19 && number.validateCreditCardNumber()

        /** 한국 번호는 010-1234-5678 모양으로 보여 줘요. */
        fun phone(tel: String): String {
            val d = digits(if (tel.startsWith("+82")) "0" + digits(tel.drop(3)).trimStart('0') else return tel.ifBlank { "" })
            return parts(d)?.joinToString("-") ?: d
        }

        /** 010 1234 5678, 02 123 4567, 031 123 4567처럼 세 토막으로 나눠요. */
        fun parts(d: String): List<String>? {
            val head = if (d.startsWith("02")) 2 else 3
            if (!d.startsWith("0") || d.length - head !in 7..8) return null
            return listOf(d.take(head), d.substring(head, d.length - 4), d.takeLast(4))
        }

        /** 저장할 때는 나라 번호를 붙여서 PC와 같은 모양으로 둬요. */
        fun plus(tel: String, country: String): String {
            val t = tel.trim(); val d = digits(t)
            return when { t.isEmpty() || t.startsWith("+") -> if (t.isEmpty()) "" else "+$d"; country == "KR" && d.startsWith("0") -> "+82" + d.drop(1); else -> d }
        }

        /** 주소의 앞 두 낱말을 시·도와 시·군·구로 써요. 외국 사이트의 나뉜 칸에 들어가요. */
        fun region(street: String): Pair<String, String> {
            val w = street.trim().split(Regex("\\s+"))
            val one = w.getOrNull(0)?.takeIf { Regex("(특별시|광역시|특별자치시|특별자치도|도|시|서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|전북|전남|경북|경남|제주)$").containsMatchIn(it) }.orEmpty()
            val two = if (one.isEmpty()) "" else w.getOrNull(1)?.takeIf { Regex("[시군구]$").containsMatchIn(it) }.orEmpty()
            return one to two
        }
    }
}
