package kr.andold.stock.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import kr.andold.stock.domain.DividendHistoryDomain;
import kr.andold.stock.domain.ItemDomain;
import kr.andold.stock.domain.PriceDomain;
import kr.andold.stock.param.DividendHistoryParam;
import kr.andold.stock.param.PriceParam;
import kr.andold.stock.service.DividendHistoryService;
import kr.andold.stock.service.ItemService;
import kr.andold.stock.service.PriceService;
import kr.andold.stock.service.StockService;
import kr.andold.utils.Utility;
import lombok.extern.slf4j.Slf4j;

//	일요일 작업(StockCompileJob 다음 CompilePriceEarningsRatioJob) 뒤의 배당수익률 확인 #84
//	DB 조회와 저장만 목록으로 바꾸고 계산은 실제 코드로 한다
@Slf4j
public class CompilePriceEarningsRatioJobNoSpringBootTest {
	private final LocalDate today = LocalDate.now(Utility.ZONE_ID_KST);
	private final int thisYear = today.getYear();

	private final List<ItemDomain> items = new ArrayList<>();
	private final List<DividendHistoryDomain> dividends = new ArrayList<>();
	private final List<PriceDomain> prices = new ArrayList<>();

	private final StockService stockService = new StockService();
	private final CompilePriceEarningsRatioJob job = new CompilePriceEarningsRatioJob();

	@BeforeEach
	public void before() {
		log.info(Utility.HR);

		ItemService itemService = spy(new ItemService());
		doReturn(items).when(itemService).search(any());
		doReturn(items).when(itemService).update(anyList());
		doReturn(0).when(itemService).remove(anyList());

		DividendHistoryService dividendHistoryService = spy(new DividendHistoryService());
		doAnswer(invocation -> {
			DividendHistoryParam param = invocation.getArgument(0);
			return dividends.stream().filter(dividend -> param == null || !dividend.getBase().before(param.getStart())).collect(Collectors.toList());
		}).when(dividendHistoryService).search(any());
		doReturn(dividends).when(dividendHistoryService).update(anyList());
		doReturn(0).when(dividendHistoryService).remove(anyList());

		PriceService priceService = spy(new PriceService());
		doAnswer(invocation -> {
			PriceParam param = invocation.getArgument(0);
			return prices.stream().filter(price -> param == null || !price.getBase().before(param.getStart())).collect(Collectors.toList());
		}).when(priceService).search(any());
		doReturn(prices).when(priceService).update(anyList());
		doReturn(0).when(priceService).remove(anyList());

		for (Object target : List.of(stockService, job)) {
			ReflectionTestUtils.setField(target, "itemService", itemService);
			ReflectionTestUtils.setField(target, "dividendHistoryService", dividendHistoryService);
			ReflectionTestUtils.setField(target, "priceService", priceService);
		}
	}

	//	최근에 배당이 없었어도 작년 배당 전체로 계산한다. 이미 0이 된 값도 되살린다
	@Test
	public void lastYearDividend() throws Exception {
		add("000001", 0f, LocalDate.of(thisYear - 1, 3, 31), LocalDate.of(thisYear - 1, 9, 30));

		sunday();

		assertEquals(3f, ratio("000001"), 0.001f);
	}

	//	재작년 연말 배당이 마지막이면 지난해 결산 배당이 아직 등록되지 않았을 수 있으니 그대로 둔다
	@Test
	public void waitingForYearEndDividend() throws Exception {
		add("000002", 1.5f, LocalDate.of(thisYear - 2, 12, 31));

		sunday();

		assertEquals(1.5f, ratio("000002"), 0.001f);
	}

	//	그보다 오래 배당이 없으면 0으로 한다
	@Test
	public void stoppedDividend() throws Exception {
		add("000003", 1.5f, LocalDate.of(thisYear - 3, 12, 31));

		sunday();

		assertEquals(0f, ratio("000003"), 0.001f);
	}

	private void sunday() throws Exception {
		stockService.compile(today.minusWeeks(2));
		job.call();
	}

	//	주가는 늘 10,000원, 배당은 한 번에 150원(1.5%)
	private void add(String code, float ratio, LocalDate... bases) {
		items.add(ItemDomain.builder().code(code).priceEarningsRatio(ratio).build());
		prices.add(PriceDomain.builder().code(code).base(toDate(today)).closing(10000).build());
		for (LocalDate base : bases) {
			dividends.add(DividendHistoryDomain.builder().code(code).base(toDate(base)).dividend(150).build());
			prices.add(PriceDomain.builder().code(code).base(toDate(base)).closing(10000).build());
		}
	}

	private float ratio(String code) {
		return items.stream().filter(item -> code.equals(item.getCode())).findFirst().orElseThrow().getPriceEarningsRatio();
	}

	private static Date toDate(LocalDate date) {
		return Date.from(date.atStartOfDay(Utility.ZONE_ID_KST).toInstant());
	}

}
