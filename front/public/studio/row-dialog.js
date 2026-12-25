// 개수와 거리를 정해 줄지어 복제하는 창. 복제는 editor.js 가 한다.

const $ = (id) => document.getElementById(id);

const rowForm = $("row-form");

/** @param copy 개수와 거리([x, y, z])를 받아 복제하는 함수. 하지 못하면 이유, 했으면 null 을 준다 */
export function mountRowDialog(copy) {
  rowForm.addEventListener("submit", (e) => {
    e.preventDefault();
    const distance = ["dx", "dy", "dz"].map((k) => Number(rowForm[k].value));
    const error = copy(Number(rowForm.count.value), distance);
    $("row-error").textContent = error;
    $("row-error").hidden = !error;
    if (!error) $("row-dialog").close();
  });
  $("row-cancel").onclick = () => $("row-dialog").close();
}

/** @param distance 옆(+x)으로 옮길 거리의 처음 값 */
export function showRowDialog(distance, dimension) {
  rowForm.dx.value = distance;
  rowForm.dy.value = 0;
  rowForm.dz.value = 0;
  rowForm.dz.disabled = dimension === "2d";
  $("row-error").hidden = true;
  $("row-dialog").showModal();
  rowForm.count.select();
}
