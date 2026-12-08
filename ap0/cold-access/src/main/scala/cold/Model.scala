package cold

// 1.1.0, RR-V8 (docs/v1-1/report.md): the two models of Validation's cold measurement (E-V35), of the same shape.
// `BBooking` is the first class a fresh JVM reads (Validation's bench.BBooking), `Booking` the next (its tests.Booking),
// whose cold time A-V8 budgets at 5 ms and Validation measured at medians of 8.7 to 11.0 ms.

// ---- the first class ----

final case class BSeason(name: String, end: Int)

final case class BAddress(@NotBlank street: String, @Size(min = 5, max = 5) zip: String)

object BEndWithinSeason extends Rule

final case class BBooking(
    @NotBlank name: String,
    @NotBlank @Size(min = 3, max = 8) @Pattern(regexp = "[a-z0-9_]*") login: String,
    @Email email: String,
    @Min(0) start: Int,
    @GreaterThan("start", message = "{app.booking.end-after-start}")
    @Satisfies(BEndWithinSeason, message = "{app.booking.end-in-season}") end: Int,
    season: BSeason,
    @Valid addresses: List[BAddress]
)

object BBooking:
  val valid: BBooking =
    BBooking("Ada", "ada_l", "ada@example.org", 10, 20, BSeason("summer", 30), List(BAddress("Main St 1", "12345")))

// ---- the next class ----

/** A trait with a constrained abstract member: `Booking` inherits its constraint (8.7). */
trait Named:
  @NotBlank def name: String

final case class Season(name: String, end: Int)

final case class Address(@NotBlank street: String, @Size(min = 5, max = 5) zip: String)

object EndWithinSeason extends Rule

final case class Booking(
    name: String,
    @Username(max = 8) login: String,
    @Email email: String,
    @Min(0) start: Int,
    @GreaterThan("start") @Satisfies(EndWithinSeason, message = "{app.booking.end-in-season}") end: Int,
    season: Season,
    @Valid addresses: List[Address],
    @Each(Array(new NotBlank(), new Size(max = 10))) tags: List[String],
    @EachKey(Array(new Size(min = 2, max = 2))) @EachValue(Array(new Min(0))) quotas: Map[String, Int],
    @NotBlank(groups = Array(classOf[Publication])) teaser: String,
    @Valid home: Option[Address],
    @Slug(groups = Array(classOf[Basic])) @Size(max = 5, groups = Array(classOf[Expensive])) slug: String
) extends Named

object Booking:
  val valid: Booking = Booking(
    name = "Ada",
    login = "ada_l",
    email = "ada@example.org",
    start = 10,
    end = 20,
    season = Season("summer", 30),
    addresses = List(Address("Main St 1", "12345")),
    tags = List("jazz"),
    quotas = Map("DE" -> 3),
    teaser = "Live",
    home = Some(Address("Home 2", "54321")),
    slug = "gig"
  )
