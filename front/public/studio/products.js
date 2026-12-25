// 게임에서 파는 상품. 맵과 달리 "저장"을 기다리지 않고, 등록을 누르면 바로 서버에 저장된다.
import * as api from "./api.js";

const $ = (id) => document.getElementById(id);

const formatPrice = (price) => price.toLocaleString("ko-KR") + "코인";

export function mountProducts() {
  $("product-form").onsubmit = add;
  refresh();
}

async function refresh() {
  const r = await api.getProducts();
  if (r.error) $("product-list").textContent = r.error.msg;
  else render(r.data);
}

async function add(e) {
  e.preventDefault();
  const form = e.target;
  const product = {
    code: form.productCode.value,
    name: form.productName.value.trim(),
    price: form.productPrice.valueAsNumber,
  };
  if (
    !confirm(
      `${product.name} (${product.code})을(를) ${formatPrice(product.price)}에 등록할까요?\n` +
        "등록한 상품은 고치거나 지울 수 없고, 상품이 있는 게임은 삭제할 수 없습니다.",
    )
  )
    return;

  const button = form.querySelector("button");
  button.disabled = true; // 두 번 눌러 "이미 등록한 코드" 오류가 나지 않게
  const r = await api.addProduct(product);
  // 실패해도 다시 읽는다. 응답만 끊겼거나 다른 탭에서 먼저 등록했으면 서버에는 이미 있다
  await refresh();
  button.disabled = false;
  if (!r.error) form.reset();
  else if (["500-0", "503-0"].includes(r.error.resultCode))
    // 지울 수 없는 상품을 다른 코드로 또 등록하지 않게, 실패했다고 단정하지 않는다
    alert(
      "등록됐는지 확인하지 못했습니다. 상품 목록을 확인하고, 없으면 같은 코드로 다시 등록해 주세요.",
    );
  else alert("등록 실패: " + r.error.msg);
}

function render(products) {
  if (!products.length) {
    $("product-list").innerHTML = '<li class="muted">등록된 상품 없음</li>';
    return;
  }
  $("product-list").replaceChildren(
    ...products.map(({ code, name, price }) => {
      const li = document.createElement("li");
      const codeEl = document.createElement("code");
      codeEl.textContent = code;
      li.append(codeEl, ` ${name} · ${formatPrice(price)}`);
      return li;
    }),
  );
}
