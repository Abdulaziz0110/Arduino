package uz.ardumobil.engine.compile

/** Plata tavsifi (Arduino boards.txt dagi qiymatlar asosida). */
data class Board(
    val id: String,
    val title: String,
    val mcu: String,
    val fcpu: Long,
    val variant: String,
    val boardDefine: String,
    val multilib: String,
    val flashMax: Int,
    val ramMax: Int,
    val uploadBaud: Int,
    val pageSize: Int,
    val signature: ByteArray,
) {
    override fun equals(other: Any?): Boolean = other is Board && other.id == id
    override fun hashCode(): Int = id.hashCode()
}

object Boards {
    private val SIG_328P = byteArrayOf(0x1E, 0x95.toByte(), 0x0F)

    val NANO_OLD = Board(
        id = "nano_old",
        title = "Arduino Nano (ATmega328P, Old Bootloader)",
        mcu = "atmega328p", fcpu = 16_000_000L, variant = "eightanaloginputs",
        boardDefine = "ARDUINO_AVR_NANO", multilib = "avr5",
        flashMax = 30720, ramMax = 2048, uploadBaud = 57600, pageSize = 128, signature = SIG_328P,
    )
    val NANO_NEW = NANO_OLD.copy(
        id = "nano_new", title = "Arduino Nano (ATmega328P)",
        flashMax = 30720, uploadBaud = 115200,
    )
    val UNO = Board(
        id = "uno", title = "Arduino Uno",
        mcu = "atmega328p", fcpu = 16_000_000L, variant = "standard",
        boardDefine = "ARDUINO_AVR_UNO", multilib = "avr5",
        flashMax = 32256, ramMax = 2048, uploadBaud = 115200, pageSize = 128, signature = SIG_328P,
    )

    val ALL = listOf(NANO_OLD, NANO_NEW, UNO)

    fun byId(id: String?): Board = ALL.firstOrNull { it.id == id } ?: NANO_OLD
}
