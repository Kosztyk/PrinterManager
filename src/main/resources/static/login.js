(function(){
  const loginForm = document.getElementById('loginForm');
  const bootstrapForm = document.getElementById('bootstrapUserForm');
  const bootstrapWrap = document.getElementById('bootstrapCardWrap');
  const alertBox = document.getElementById('pageAlert');

  function show(msg, kind='danger') {
    alertBox.className = `alert alert-${kind}`;
    alertBox.textContent = msg;
    alertBox.classList.remove('d-none');
  }

  async function bootstrapStatus() {
    try {
      const resp = await fetch('/auth/bootstrap-status', { credentials: 'same-origin' });
      if (!resp.ok) return;
      const data = await resp.json();
      bootstrapWrap.hidden = !data.allowCreateUser;
    } catch (_e) {
      bootstrapWrap.hidden = true;
    }
  }

  loginForm.addEventListener('submit', async (e)=>{
    e.preventDefault();
    try {
      const resp = await fetch('/auth/login', {
        method:'POST',
        headers:{'Content-Type':'application/json'},
        credentials:'same-origin',
        body: JSON.stringify({
          username: document.getElementById('username').value,
          password: document.getElementById('password').value
        })
      });
      const data = await resp.json();
      if (!resp.ok) {
        show(data.message || data.error || 'Login failed');
        return;
      }
      window.location.href = '/index.html';
    } catch (err) {
      show(err.message || String(err));
    }
  });

  if (bootstrapForm) {
    bootstrapForm.addEventListener('submit', async (e)=>{
      e.preventDefault();
      try {
        const resp = await fetch('/auth/bootstrap-create-user', {
          method: 'POST',
          headers: {'Content-Type': 'application/json'},
          credentials:'same-origin',
          body: JSON.stringify({
            username: document.getElementById('bootstrapUsername').value,
            email: document.getElementById('bootstrapEmail').value,
            password: document.getElementById('bootstrapPassword').value
          })
        });
        const data = await resp.json();
        if (!resp.ok) {
          show(data.message || data.error || 'Failed to create admin user');
          await bootstrapStatus();
          return;
        }
        window.location.href = '/index.html';
      } catch (err) {
        show(err.message || String(err));
      }
    });
  }

  bootstrapStatus();
})();
