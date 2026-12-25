// 공 모양 본체에 눈이나 점을 붙이고 함께 옮긴다. 붙인 것은 닿아도 아무 일이 없다
const add = ([x, y], dx, dy) => [x + dx, y + dy, 0];

function dress(body, pieces) {
  const parts = pieces.map(([dx, dy, size, color, depth]) => ({
    dx, dy,
    part: workspace.create({ name: 'Deco', shape: 'Ball', position: add(body.position, dx, dy), size: [size, size, depth], color, canCollide: false }),
  }));
  return {
    moveTo: (to, seconds) => {
      for (const { part, dx, dy } of parts) part.moveTo(add(to, dx, dy), seconds);
      return body.moveTo([to[0], to[1], 0], seconds);
    },
    destroy: () => { for (const { part } of parts) part.destroy(); body.destroy(); },
  };
}

// [옆, 위, 지름, 색, 앞뒤 길이]. 2D에서는 앞뒤로 길어야 본체 앞으로 나와 보인다
return {
  dress,
  EYES: [[-0.45, 0.25, 0.8, '#ffffff', 3], [0.45, 0.25, 0.8, '#ffffff', 3], [-0.35, 0.2, 0.4, '#201020', 3.6], [0.35, 0.2, 0.4, '#201020', 3.6]],
  SPOTS: [[-0.6, 0.3, 0.7, '#ffffff', 3], [0.6, 0.4, 0.6, '#ffffff', 3], [0.05, -0.4, 0.6, '#ffffff', 3]],
};
