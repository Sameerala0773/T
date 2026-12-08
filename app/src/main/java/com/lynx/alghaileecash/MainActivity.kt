package com.lynx.alghaileecash

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.lynx.alghaileecash.databinding.ActivityMainBinding
import com.lynx.alghaileecash.databinding.ItemCryptoCoinBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

data class CryptoAsset(
    val id: String,
    val symbol: String,
    val name: String,
    var priceUsd: Double,
    var change24h: Double
)

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var currentStep = 1
    private var countryCode = "+967"
    private var generatedOtp = ""
    private var phoneVerified = false
    private var selfieUri: Uri? = null
    private var tempCameraUri: Uri? = null

    private var usdBalance = 250.0
    private val yerRate = 530.0
    private val txHistory = mutableListOf<String>()
    private val coins = mutableListOf(
        CryptoAsset("tether", "USDT", "USDT (TRC20)", 1.00, 0.01),
        CryptoAsset("bitcoin", "BTC", "Bitcoin (BTC)", 96500.0, 1.85),
        CryptoAsset("ethereum", "ETH", "Ethereum (ETH)", 3450.0, 1.20),
        CryptoAsset("tron", "TRX", "TRON (TRX)", 0.24, 2.40),
        CryptoAsset("binancecoin", "BNB", "BNB Smart Chain", 640.0, 0.90),
        CryptoAsset("solana", "SOL", "Solana (SOL)", 215.0, 3.10)
    )
    private lateinit var coinAdapter: CoinAdapter

    private val camPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) launchCamera() else pickGalleryLauncher.launch(arrayOf("image/*"))
    }
    private val takePictureLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok && tempCameraUri != null) {
            selfieUri = tempCameraUri
            binding.ivSelfie.setImageURI(tempCameraUri)
            binding.btnCaptureSelfie.text = "إعادة التقاط السيلفي ✓"
        }
    }
    private val pickGalleryLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selfieUri = uri
            binding.ivSelfie.setImageURI(uri)
            binding.btnCaptureSelfie.text = "إعادة التقاط السيلفي ✓"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val prefs = getSharedPreferences("alghailee_prefs", MODE_PRIVATE)
        usdBalance = prefs.getFloat("usd_bal", 250.0f).toDouble()
        val savedCode = prefs.getString("kyc_code", "") ?: ""
        if (savedCode.isNotBlank()) {
            binding.tvSavedCodes.text = "الأكواد المحفوظة: $savedCode (اضغط للاختيار)"
            binding.tvSavedCodes.setOnClickListener { binding.etLoginCode.setText(savedCode) }
        }

        setupDashboard()

        if (prefs.getBoolean("logged_in", false) && savedCode.isNotBlank()) {
            showDashboard(savedCode)
        } else {
            showLoginScreen()
        }

        binding.btnSupportChat.setOnClickListener { showSupportDialog() }
        binding.btnMerchantSettings.setOnClickListener { showMerchantSettingsDialog() }

        binding.btnPasteCode.setOnClickListener {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
            if (clip.isNotBlank()) binding.etLoginCode.setText(clip)
        }

        binding.btnLogin.setOnClickListener {
            val entered = binding.etLoginCode.text.toString().trim()
            if (entered.isEmpty()) {
                Toast.makeText(this, "أدخل كود العميل أو أنشئ حساباً جديداً", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.edit().putBoolean("logged_in", true).putString("kyc_code", entered).apply()
            showDashboard(entered)
        }

        binding.btnGoToKyc.setOnClickListener {
            binding.layoutLoginScreen.visibility = View.GONE
            binding.layoutDashboard.visibility = View.GONE
            binding.layoutKycFlow.visibility = View.VISIBLE
            binding.tvHeaderSub.text = "التحقق من الهوية - KYC"
            showStep(1)
        }

        binding.tvForgotCode.setOnClickListener {
            val et = EditText(this).apply { hint = "أدخل رقم الهاتف المسجل" }
            AlertDialog.Builder(this)
                .setTitle("استرجاع كود العميل")
                .setMessage("أدخل رقم الهاتف المسجّل لدينا لاسترجاع كودك:")
                .setView(et)
                .setPositiveButton("إرسال الكود") { _, _ ->
                    val code = prefs.getString("kyc_code", "AGC-849201") ?: "AGC-849201"
                    Toast.makeText(this, "كود العميل المسجل: $code", Toast.LENGTH_LONG).show()
                }
                .setNegativeButton("إلغاء", null)
                .show()
        }

        binding.btnCountryCode.setOnClickListener {
            val codes = arrayOf("🇾🇪 +967", "🇸🇦 +966", "🇦🇪 +971", "🇪🇬 +20")
            AlertDialog.Builder(this).setTitle("اختر الدولة").setItems(codes) { _, i ->
                binding.btnCountryCode.text = codes[i]
                countryCode = codes[i].substringAfter(" ")
            }.show()
        }

        binding.btnSendOtp.setOnClickListener {
            val phone = binding.etPhone.text.toString().trim()
            if (phone.length < 7) {
                Toast.makeText(this, "أدخل رقم هاتف صحيح", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            generatedOtp = (100000 + Random.nextInt(899999)).toString()
            binding.tvOtpStatus.visibility = View.VISIBLE
            binding.tvOtpStatus.text = "تم إرسال رمز التحقق إلى $countryCode $phone (رمز التجربة: $generatedOtp)"
            binding.layoutOtpBox.visibility = View.VISIBLE
            binding.btnSendOtp.text = "تعديل الرقم / إعادة الإرسال"
        }

        binding.btnVerifyOtp.setOnClickListener {
            if (binding.etOtpCode.text.toString().trim() == generatedOtp && generatedOtp.isNotEmpty()) {
                phoneVerified = true
                binding.tvOtpStatus.text = "✅ تم التحقق من رقم الهاتف بنجاح"
            } else {
                Toast.makeText(this, "رمز التحقق غير صحيح", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnCaptureSelfie.setOnClickListener {
            val opts = arrayOf("📷 التقاط بالكاميرا", "🖼️ اختيار من المعرض")
            AlertDialog.Builder(this).setTitle("الصورة الشخصية").setItems(opts) { _, i ->
                if (i == 0) {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
                    else camPermLauncher.launch(Manifest.permission.CAMERA)
                } else {
                    pickGalleryLauncher.launch(arrayOf("image/*"))
                }
            }.show()
        }

        binding.btnPrevStep.setOnClickListener {
            if (currentStep > 1) showStep(currentStep - 1) else showLoginScreen()
        }

        binding.btnNextStep.setOnClickListener {
            if (!validateStep(currentStep)) return@setOnClickListener
            if (currentStep < 5) showStep(currentStep + 1) else submitKyc()
        }
    }

    private fun setupDashboard() {
        coinAdapter = CoinAdapter(
            coins,
            onBuy = { coin -> showTradeDialog(coin, isBuy = true) },
            onSell = { coin -> showTradeDialog(coin, isBuy = false) }
        )
        binding.rvCoins.layoutManager = LinearLayoutManager(this)
        binding.rvCoins.adapter = coinAdapter

        binding.btnRefreshPrices.setOnClickListener { fetchLiveCryptoPrices() }
        binding.btnDeposit.setOnClickListener { showDepositWithdrawDialog(isDeposit = true) }
        binding.btnWithdraw.setOnClickListener { showDepositWithdrawDialog(isDeposit = false) }
        binding.btnLogout.setOnClickListener {
            getSharedPreferences("alghailee_prefs", MODE_PRIVATE).edit().putBoolean("logged_in", false).apply()
            showLoginScreen()
        }
        fetchLiveCryptoPrices()
    }

    private fun fetchLiveCryptoPrices() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val url = "https://api.coingecko.com/api/v3/simple/price?ids=tether,bitcoin,ethereum,tron,binancecoin,solana&vs_currencies=usd&include_24hr_change=true"
                val conn = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 7000; readTimeout = 8000 }
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                conn.disconnect()
                for (c in coins) {
                    val obj = json.optJSONObject(c.id)
                    if (obj != null) {
                        c.priceUsd = obj.optDouble("usd", c.priceUsd)
                        c.change24h = obj.optDouble("usd_24h_change", c.change24h)
                    }
                }
                withContext(Dispatchers.Main) { coinAdapter.notifyDataSetChanged() }
            } catch (_: Exception) {}
        }
    }

    private fun showTradeDialog(coin: CryptoAsset, isBuy: Boolean) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 10) }
        val etUsd = EditText(this).apply {
            hint = "المبلغ بالدولار ($)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val rgPlat = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val pBinance = RadioButton(this).apply { text = "Binance (بينانس / Pay ID)"; isChecked = true }
        val pBybit = RadioButton(this).apply { text = "Bybit / OKX" }
        val pTrust = RadioButton(this).apply { text = "Trust Wallet / MetaMask / محفظة أخرى" }
        rgPlat.addView(pBinance); rgPlat.addView(pBybit); rgPlat.addView(pTrust)

        val etWallet = EditText(this).apply { hint = "عنوان المحفظة أو Binance ID *" }
        box.addView(etUsd); box.addView(rgPlat); box.addView(etWallet)

        val title = if (isBuy) "شراء ${coin.name}" else "بيع ${coin.name}"
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("تنفيذ وإرسال الطلب") { _, _ ->
                val amt = etUsd.text.toString().toDoubleOrNull() ?: 0.0
                val walletAddr = etWallet.text.toString().trim()
                if (amt <= 0.0 || walletAddr.isEmpty()) {
                    Toast.makeText(this, "أدخل المبلغ وعنوان المحفظة", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (isBuy && amt > usdBalance) {
                    Toast.makeText(this, "الرصيد غير كافٍ — أودع أولاً", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (isBuy) usdBalance -= amt else usdBalance += amt
                val qty = amt / coin.priceUsd.coerceAtLeast(0.0001)
                val qtyStr = String.format("%.4f", qty)
                val platform = when (rgPlat.checkedRadioButtonId) {
                    pBybit.id -> "Bybit / OKX"
                    pTrust.id -> "Trust Wallet / محفظة خارجية"
                    else -> "Binance"
                }
                val prefs = getSharedPreferences("alghailee_prefs", MODE_PRIVATE)
                val custName = prefs.getString("kyc_name", "عميل الغيلي كاش") ?: "عميل الغيلي كاش"
                val custCode = prefs.getString("kyc_code", "غير محدد") ?: "غير محدد"
                val opType = if (isBuy) "شراء عملات 🟢" else "بيع عملات 🟡"

                txHistory.add(0, "• $opType: $qtyStr ${coin.symbol} (\$$amt) • $platform: $walletAddr")
                updateBalanceUi()

                val msg = "💳 طلب $opType — الغيلي كاش\n" +
                    "• الاسم: $custName\n" +
                    "• كود العميل: $custCode\n" +
                    "• العملة والكمية: $qtyStr ${coin.symbol}\n" +
                    "• القيمة: \$$amt\n" +
                    "• المنصة: $platform\n" +
                    "• عنوان المحفظة: $walletAddr"
                sendMerchantNotification(msg)
            }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun showDepositWithdrawDialog(isDeposit: Boolean) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 10) }
        val etAmt = EditText(this).apply {
            hint = "المبلغ بالدولار ($)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val rg = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val m1 = RadioButton(this).apply { text = "بنك الكريمي"; isChecked = true }
        val m2 = RadioButton(this).apply { text = "محفظة كاش / النجم" }
        val m3 = RadioButton(this).apply { text = "USDT TRC20" }
        rg.addView(m1); rg.addView(m2); rg.addView(m3)
        box.addView(etAmt); box.addView(rg)

        AlertDialog.Builder(this).setTitle(if (isDeposit) "إيداع سريع ➕" else "سحب فوري 💸").setView(box)
            .setPositiveButton("تأكيد") { _, _ ->
                val amt = etAmt.text.toString().toDoubleOrNull() ?: 0.0
                if (amt <= 0.0) return@setPositiveButton
                if (!isDeposit && amt > usdBalance) {
                    Toast.makeText(this, "الرصيد غير كافٍ", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (isDeposit) usdBalance += amt else usdBalance -= amt
                val method = when (rg.checkedRadioButtonId) {
                    m2.id -> "محفظة كاش"
                    m3.id -> "USDT TRC20"
                    else -> "بنك الكريمي"
                }
                txHistory.add(0, "• ${if (isDeposit) "إيداع" else "سحب"} \$$amt عبر $method")
                updateBalanceUi()
            }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun updateBalanceUi() {
        getSharedPreferences("alghailee_prefs", MODE_PRIVATE).edit().putFloat("usd_bal", usdBalance.toFloat()).apply()
        binding.tvUsdBalance.text = String.format("$%.2f", usdBalance)
        binding.tvYerBalance.text = String.format("≈ %,.0f ر.ي", usdBalance * yerRate)
        binding.tvTxHistory.text = if (txHistory.isEmpty()) "لا توجد عمليات بعد" else txHistory.take(15).joinToString("\n")
    }

    private fun showLoginScreen() {
        binding.layoutLoginScreen.visibility = View.VISIBLE
        binding.layoutKycFlow.visibility = View.GONE
        binding.layoutDashboard.visibility = View.GONE
        binding.tvHeaderSub.text = "تداول العملات الرقمية والإيداع السريع"
    }

    private fun showDashboard(code: String) {
        binding.layoutLoginScreen.visibility = View.GONE
        binding.layoutKycFlow.visibility = View.GONE
        binding.layoutDashboard.visibility = View.VISIBLE
        binding.tvHeaderSub.text = "المحفظة البنكية والتداول"
        binding.tvVerifyBadge.text = "✅ موثق • $code"
        updateBalanceUi()
    }

    private fun showStep(step: Int) {
        currentStep = step
        binding.progressKyc.progress = step
        val titles = listOf("المعلومات الشخصية", "التحقق من الهاتف", "الغرض من الاستخدام", "الصورة الشخصية (سيلفي)", "مراجعة وتأكيد")
        binding.tvStepIndicator.text = "الخطوة $step من 5 • ${titles[step - 1]}"
        binding.step1Personal.visibility = if (step == 1) View.VISIBLE else View.GONE
        binding.step2Phone.visibility = if (step == 2) View.VISIBLE else View.GONE
        binding.step3Purpose.visibility = if (step == 3) View.VISIBLE else View.GONE
        binding.step4Selfie.visibility = if (step == 4) View.VISIBLE else View.GONE
        binding.step5Review.visibility = if (step == 5) View.VISIBLE else View.GONE
        binding.btnNextStep.text = if (step == 5) "إرسال الطلب ✅" else "التالي"

        if (step == 5) {
            val purpose = when (binding.rgPurpose.checkedRadioButtonId) {
                R.id.rbBusiness -> "استخدام تجاري"
                R.id.rbRemittance -> "تحويلات مالية"
                else -> "استخدام شخصي"
            }
            binding.tvReviewSummary.text =
                "• الاسم الرباعي: ${binding.etFullName.text}\n" +
                "• العنوان: ${binding.etAddress.text}\n" +
                "• الهاتف: $countryCode ${binding.etPhone.text} (مؤكد ✓)\n" +
                "• الغرض: $purpose\n" +
                "• الصورة الشخصية (سيلفي): مرفقة ✓"
        }
    }

    private fun validateStep(step: Int): Boolean = when (step) {
        1 -> if (binding.etFullName.text.isNullOrBlank() || binding.etAddress.text.isNullOrBlank()) {
            Toast.makeText(this, "أدخل الاسم الرباعي وعنوان السكن", Toast.LENGTH_SHORT).show(); false
        } else true
        2 -> if (!phoneVerified) {
            Toast.makeText(this, "أكمل تأكيد رقم الهاتف أولاً", Toast.LENGTH_SHORT).show(); false
        } else true
        4 -> if (selfieUri == null) {
            Toast.makeText(this, "التقط الصورة الشخصية (سيلفي)", Toast.LENGTH_SHORT).show(); false
        } else true
        5 -> if (!binding.cbAgreeTerms.isChecked) {
            Toast.makeText(this, "يجب الموافقة على الشروط والأحكام", Toast.LENGTH_SHORT).show(); false
        } else true
        else -> true
    }

    private fun submitKyc() {
        val regCode = "AGC-${100000 + Random.nextInt(899999)}"
        val fullName = binding.etFullName.text.toString().trim()
        val addr = binding.etAddress.text.toString().trim()
        val phone = "$countryCode ${binding.etPhone.text.toString().trim()}"
        val purpose = when (binding.rgPurpose.checkedRadioButtonId) {
            R.id.rbBusiness -> "استخدام تجاري"
            R.id.rbRemittance -> "تحويلات مالية"
            else -> "استخدام شخصي"
        }
        getSharedPreferences("alghailee_prefs", MODE_PRIVATE).edit()
            .putBoolean("logged_in", true)
            .putString("kyc_code", regCode)
            .putString("kyc_name", fullName)
            .putString("kyc_phone", phone)
            .apply()
        binding.tvSavedCodes.text = "الأكواد المحفوظة: $regCode"

        val kycMsg = "✅ تحقق هوية جديد (KYC) — الغيلي كاش\n" +
            "• الاسم: $fullName\n" +
            "• العنوان: $addr\n" +
            "• الهاتف المؤكد: $phone\n" +
            "• الغرض: $purpose\n" +
            "• كود العميل: $regCode"
        sendMerchantNotification(kycMsg)
        showDashboard(regCode)
    }

    private fun launchCamera() {
        val file = File(cacheDir, "selfie_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        tempCameraUri = uri
        takePictureLauncher.launch(uri)
    }

    private fun sendMerchantNotification(message: String) {
        val prefs = getSharedPreferences("alghailee_prefs", MODE_PRIVATE)
        val tgToken = prefs.getString("tg_bot_token", "") ?: ""
        val tgChatId = prefs.getString("tg_chat_id", "") ?: ""
        val webhookUrl = prefs.getString("webhook_url", "") ?: ""
        val adminWa = prefs.getString("admin_wa", "967773108100") ?: "967773108100"

        lifecycleScope.launch(Dispatchers.IO) {
            var sentRemote = false
            if (tgToken.isNotBlank() && tgChatId.isNotBlank()) {
                try {
                    val payload = JSONObject().put("chat_id", tgChatId).put("text", message).toString()
                    val conn = (URL("https://api.telegram.org/bot$tgToken/sendMessage").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"; doOutput = true
                        connectTimeout = 8000; readTimeout = 10000
                        setRequestProperty("Content-Type", "application/json")
                    }
                    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    if (conn.responseCode in 200..299) sentRemote = true
                    conn.disconnect()
                } catch (_: Exception) {}
            }
            if (webhookUrl.isNotBlank()) {
                try {
                    val payload = JSONObject().put("text", message).toString()
                    val conn = (URL(webhookUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"; doOutput = true
                        connectTimeout = 8000; readTimeout = 10000
                        setRequestProperty("Content-Type", "application/json")
                    }
                    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    if (conn.responseCode in 200..299) sentRemote = true
                    conn.disconnect()
                } catch (_: Exception) {}
            }
            withContext(Dispatchers.Main) {
                if (sentRemote) {
                    Toast.makeText(this@MainActivity, "✅ تم إرسال التفاصيل للإدارة بنجاح", Toast.LENGTH_LONG).show()
                } else if (adminWa.isNotBlank()) {
                    val waUrl = "https://wa.me/${adminWa.filter { it.isDigit() }}?text=${java.net.URLEncoder.encode(message, "UTF-8")}"
                    startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(waUrl)))
                } else {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("📩 تفاصيل الطلب المرسل")
                        .setMessage("$message\n\n(اضبط Telegram Bot أو رقم واتساب الإدارة من زر «الإدارة ⚙️» للإرسال التلقائي المباشر)")
                        .setPositiveButton("مشاركة عبر واتساب") { _, _ ->
                            val i = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_TEXT, message)
                            }
                            startActivity(android.content.Intent.createChooser(i, "إرسال الطلب"))
                        }
                        .setNegativeButton("إغلاق", null)
                        .show()
                }
            }
        }
    }

    private fun showMerchantSettingsDialog() {
        val prefs = getSharedPreferences("alghailee_prefs", MODE_PRIVATE)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 10) }
        val etTgToken = EditText(this).apply {
            hint = "Telegram Bot Token (للاستلام التلقائي)"
            setText(prefs.getString("tg_bot_token", ""))
        }
        val etTgChat = EditText(this).apply {
            hint = "Telegram Chat ID"
            setText(prefs.getString("tg_chat_id", ""))
        }
        val etWa = EditText(this).apply {
            hint = "رقم واتساب الإدارة (مثل 967770000000)"
            setText(prefs.getString("admin_wa", "967773108100"))
        }
        val etWebhook = EditText(this).apply {
            hint = "رابط Webhook URL (اختياري)"
            setText(prefs.getString("webhook_url", ""))
        }
        box.addView(etTgToken); box.addView(etTgChat); box.addView(etWa); box.addView(etWebhook)

        AlertDialog.Builder(this)
            .setTitle("⚙️ إعدادات استلام الطلبات والتحقق")
            .setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                prefs.edit()
                    .putString("tg_bot_token", etTgToken.text.toString().trim())
                    .putString("tg_chat_id", etTgChat.text.toString().trim())
                    .putString("admin_wa", etWa.text.toString().trim())
                    .putString("webhook_url", etWebhook.text.toString().trim())
                    .apply()
                Toast.makeText(this, "✅ تم حفظ قنوات الاستلام", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showSupportDialog() {
        val et = EditText(this).apply { hint = "اكتب سؤالك أو مشكلتك..." }
        AlertDialog.Builder(this)
            .setTitle("🤖 دعم الغيلي كاش الذكي")
            .setMessage("صباح الخير عميلنا العزيز! أنا المساعد الذكي في الغيلي كاش، كيف أساعدك؟")
            .setView(et)
            .setPositiveButton("إرسال لواتساب الدعم 💬") { _, _ ->
                val txt = et.text.toString().trim().ifEmpty { "مرحباً، أحتاج مساعدة في الغيلي كاش" }
                val waUrl = "https://wa.me/967773108100?text=${java.net.URLEncoder.encode(txt, "UTF-8")}"
                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(waUrl)))
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    inner class CoinAdapter(
        private val items: List<CryptoAsset>,
        private val onBuy: (CryptoAsset) -> Unit,
        private val onSell: (CryptoAsset) -> Unit
    ) : RecyclerView.Adapter<CoinAdapter.VH>() {
        override fun onCreateViewHolder(p: ViewGroup, v: Int) = VH(ItemCryptoCoinBinding.inflate(LayoutInflater.from(p.context), p, false))
        override fun getItemCount() = items.size
        override fun onBindViewHolder(h: VH, pos: Int) = h.bind(items[pos])
        inner class VH(private val b: ItemCryptoCoinBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(c: CryptoAsset) {
                b.tvCoinName.text = c.name
                val sign = if (c.change24h >= 0) "+" else ""
                b.tvCoinPrice.text = String.format("$%.2f  •  %s%.2f%%", c.priceUsd, sign, c.change24h)
                b.tvCoinPrice.setTextColor(if (c.change24h >= 0) Color.parseColor("#10B981") else Color.parseColor("#F43F5E"))
                b.btnCoinBuy.setOnClickListener { onBuy(c) }
                b.btnCoinSell.setOnClickListener { onSell(c) }
            }
        }
    }
}
